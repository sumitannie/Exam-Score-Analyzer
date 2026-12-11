"""
Hugging Face Gradio Space launcher for Exam & Test Score Analyzer.

What this file does without modifying any Java or C++ logic:
  1. Compiles engine/score_analyzer.cpp -> engine/score_analyzer (or .exe on Windows).
  2. Compiles backend/com/exam/analyzer/*.java -> out/.
  3. Starts the Java HttpServer on an internal local port.
  4. Launches a FastAPI + Gradio server on port 7860 (or PORT / GRADIO_SERVER_PORT),
     reverse-proxying /, /styles.css, and /analyze directly to the Java server
     while mounting a minimal Gradio page at /gradio so Hugging Face Spaces
     marks the Space as Running and serves the web app on the Space URL.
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

    conn = http.client.HTTPConnection("127.0.0.1", java_port, timeout=15)
    try:
        conn.request(method, target, body=body if body else None, headers=headers)
        resp = conn.getresponse()
        resp_body = resp.read()
        resp_content_type = resp.getheader("Content-Type", "text/html; charset=utf-8")
        return resp.status, resp_content_type, resp_body
    finally:
        conn.close()


def create_app(java_port: int) -> FastAPI:
    app = FastAPI(title="Exam & Test Score Analyzer")

    # Mount minimal Gradio UI at /gradio first so catch-all proxy handles /, /styles.css, and /analyze.
    with gr.Blocks(title="Exam & Test Score Analyzer") as demo:
        gr.Markdown(
            "# Exam & Test Score Analyzer\n\n"
            "The zero-JavaScript Java + C++ web application is served directly at [`/`](/)."
        )

    app = gr.mount_gradio_app(app, demo, path="/gradio")

    @app.api_route("/{full_path:path}", methods=["GET", "POST"])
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
    public_port = int(os.environ.get("PORT", os.environ.get("GRADIO_SERVER_PORT", "7860")))
    java_port = 8080 if public_port != 8080 else 8081

    compile_project()
    start_java_server(java_port)

    app = create_app(java_port)
    print(f"Serving Gradio + reverse proxy on http://0.0.0.0:{public_port}")
    uvicorn.run(app, host="0.0.0.0", port=public_port)


if __name__ == "__main__":
    main()
