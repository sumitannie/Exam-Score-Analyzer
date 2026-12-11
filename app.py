"""
Hugging Face Gradio Space launcher for Exam & Test Score Analyzer.

What this file does without modifying any Java or C++ logic:
  1. Compiles engine/score_analyzer.cpp -> engine/score_analyzer (or .exe on Windows).
  2. Compiles backend/com/exam/analyzer/*.java -> out/.
  3. Starts the Java HttpServer on port 8080 (or an open local port if 8080 is busy).
  4. Launches FastAPI + Gradio on 0.0.0.0 using GRADIO_SERVER_PORT / PORT (default 7860),
     automatically selecting an open port if 7860 is already in use, and reverse-proxies
     /, /styles.css, and /analyze directly to http://127.0.0.1:<java_port>.
"""

import asyncio
import atexit
import glob
import http.client
import os
import socket
import subprocess
import sys
import time
from typing import Optional, Tuple

import gradio as gr
import uvicorn
from fastapi import FastAPI, Request, Response


def is_port_available(host: str, port: int) -> bool:
    check_host = "127.0.0.1" if host == "0.0.0.0" else host
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as probe:
        probe.settimeout(0.2)
        if probe.connect_ex((check_host, port)) == 0:
            return False

    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        try:
            sock.bind((host, port))
            return True
        except OSError:
            return False


def find_available_port(host: str, preferred_port: int, exclude: Optional[int] = None) -> int:
    if preferred_port > 0 and preferred_port != exclude and is_port_available(host, preferred_port):
        return preferred_port

    for offset in range(1, 25):
        candidate = preferred_port + offset
        if candidate <= 65535 and candidate != exclude and is_port_available(host, candidate):
            return candidate

    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.bind((host, 0))
        chosen = int(sock.getsockname()[1])
        if chosen == exclude:
            return find_available_port(host, chosen + 1, exclude=exclude)
        return chosen


def parse_port_env(var_names: Tuple[str, ...], default_port: int) -> int:
    for name in var_names:
        raw = os.environ.get(name, "").strip()
        if not raw:
            continue
        try:
            parsed = int(raw)
            if 1 <= parsed <= 65535:
                return parsed
        except ValueError:
            continue
    return default_port


def compile_project() -> None:
    os.makedirs("engine", exist_ok=True)
    os.makedirs("out", exist_ok=True)

    cpp_output = "engine/score_analyzer.exe" if sys.platform.startswith("win") else "engine/score_analyzer"
    print(f"Compiling C++ engine -> {cpp_output}")
    subprocess.run(
        ["g++", "-std=c++11", "-O2", "-Wall", "-Wextra", "engine/score_analyzer.cpp", "-o", cpp_output],
        check=True,
    )

    java_files = sorted(glob.glob("backend/com/exam/analyzer/*.java"))
    if not java_files:
        raise RuntimeError("No Java source files found under backend/com/exam/analyzer/.")

    print(f"Compiling {len(java_files)} Java source files -> out/")
    subprocess.run(["javac", "-d", "out", *java_files], check=True)


def wait_for_port(host: str, port: int, proc: subprocess.Popen, timeout_seconds: float = 15.0) -> None:
    deadline = time.monotonic() + timeout_seconds
    while time.monotonic() < deadline:
        if proc.poll() is not None:
            raise RuntimeError(f"Java server exited early with code {proc.returncode}.")
        try:
            with socket.create_connection((host, port), timeout=0.5):
                return
        except OSError:
            time.sleep(0.2)
    raise TimeoutError(f"Java server did not start on {host}:{port} within {timeout_seconds}s.")


def start_java_server(java_port: int) -> subprocess.Popen:
    env = os.environ.copy()
    env["PORT"] = str(java_port)
    proc = subprocess.Popen(["java", "-cp", "out", "com.exam.analyzer.Main"], env=env)

    def cleanup() -> None:
        if proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()

    atexit.register(cleanup)
    wait_for_port("127.0.0.1", java_port, proc)
    print(f"Java backend ready on http://127.0.0.1:{java_port}")
    return proc


def forward_to_java(
    java_port: int, method: str, target: str, body: bytes, content_type: Optional[str]
) -> Tuple[int, str, bytes]:
    headers = {}
    if content_type:
        headers["Content-Type"] = content_type

    upstream_method = "GET" if method == "HEAD" else method
    conn = http.client.HTTPConnection("127.0.0.1", java_port, timeout=15)
    try:
        conn.request(upstream_method, target, body=body if body else None, headers=headers)
        resp = conn.getresponse()
        resp_body = b"" if method == "HEAD" else resp.read()
        resp_content_type = resp.getheader("Content-Type", "text/html; charset=utf-8")
        return resp.status, resp_content_type, resp_body
    finally:
        conn.close()


def create_app(java_port: int) -> FastAPI:
    app = FastAPI(title="Exam & Test Score Analyzer")

    # Mount lightweight Gradio UI at /gradio first so the proxy handles /, /styles.css, and /analyze.
    with gr.Blocks(title="Exam & Test Score Analyzer") as demo:
        gr.Markdown(
            "# Exam & Test Score Analyzer\n\n"
            "The zero-JavaScript Java + C++ web application is served at [`/`](/)."
        )

    app = gr.mount_gradio_app(app, demo, path="/gradio")

    @app.api_route("/{full_path:path}", methods=["GET", "HEAD", "POST"])
    async def proxy_to_java(request: Request, full_path: str) -> Response:
        target = "/" + full_path if full_path else "/"
        if request.url.query:
            target = f"{target}?{request.url.query}"

        body = await request.body()
        content_type = request.headers.get("content-type")
        status, resp_content_type, resp_body = await asyncio.to_thread(
            forward_to_java, java_port, request.method, target, body, content_type
        )
        return Response(content=resp_body, status_code=status, media_type=resp_content_type)

    return app


def main() -> None:
    compile_project()

    java_port = find_available_port("127.0.0.1", 8080)
    start_java_server(java_port)

    preferred_public_port = parse_port_env(("GRADIO_SERVER_PORT", "PORT"), 7860)
    public_port = find_available_port("0.0.0.0", preferred_public_port, exclude=java_port)
    if public_port != preferred_public_port:
        print(f"Port {preferred_public_port} is already in use; launching on available port {public_port}.")

    app = create_app(java_port)
    print(f"Serving Gradio + reverse proxy on http://0.0.0.0:{public_port}")
    uvicorn.run(app, host="0.0.0.0", port=public_port)


if __name__ == "__main__":
    main()
