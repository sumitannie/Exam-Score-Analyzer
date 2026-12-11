"""
Hugging Face Gradio Space launcher for Exam & Test Score Analyzer.

What this file does without modifying any Java, C++, or HTML files:
  1. Compiles engine/score_analyzer.cpp -> engine/score_analyzer (or .exe on Windows).
  2. Compiles backend/com/exam/analyzer/*.java -> out/.
  3. Picks an unused local port via socket bind(('127.0.0.1', 0)) and starts
     java -cp out com.exam.analyzer.Main on that port.
  4. Picks an unused port via socket bind(('127.0.0.1', 0)) for Gradio's server_port,
     launches Gradio with server_name="0.0.0.0", and embeds/proxies the Java web app
     on the same origin at /score-app, /styles.css, and /analyze.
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
from starlette.requests import Request
from starlette.responses import Response
from starlette.routing import Route


def get_unused_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.bind(("127.0.0.1", 0))
        return int(sock.getsockname()[1])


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

        # Keep Load Sample Data and Reset links inside the /score-app iframe route.
        if "text/html" in resp_content_type and resp_body:
            html_text = resp_body.decode("utf-8")
            html_text = html_text.replace('href="/?sample=1"', 'href="/score-app?sample=1"')
            html_text = html_text.replace('href="/"', 'href="/score-app"')
            resp_body = html_text.encode("utf-8")

        return resp.status, resp_content_type, resp_body
    finally:
        conn.close()


def attach_proxy_routes(demo: gr.Blocks, java_port: int) -> None:
    async def proxy_score_app(request: Request) -> Response:
        target = "/"
        if request.url.query:
            target = f"/?{request.url.query}"
        status, resp_content_type, resp_body = await asyncio.to_thread(
            forward_to_java, java_port, request.method, target, b"", None
        )
        return Response(content=resp_body, status_code=status, media_type=resp_content_type)

    async def proxy_styles(request: Request) -> Response:
        status, resp_content_type, resp_body = await asyncio.to_thread(
            forward_to_java, java_port, request.method, "/styles.css", b"", None
        )
        return Response(content=resp_body, status_code=status, media_type=resp_content_type)

    async def proxy_analyze(request: Request) -> Response:
        body = await request.body()
        content_type = request.headers.get("content-type")
        status, resp_content_type, resp_body = await asyncio.to_thread(
            forward_to_java, java_port, request.method, "/analyze", body, content_type
        )
        return Response(content=resp_body, status_code=status, media_type=resp_content_type)

    proxy_routes = [
        Route("/score-app", proxy_score_app, methods=["GET", "HEAD"]),
        Route("/styles.css", proxy_styles, methods=["GET", "HEAD"]),
        Route("/analyze", proxy_analyze, methods=["POST"]),
    ]
    # Prepend so these routes match before Gradio's default handlers.
    demo.app.router.routes[:0] = proxy_routes


def main() -> None:
    compile_project()

    java_port = get_unused_port()
    java_proc = start_java_server(java_port)

    gradio_port = get_unused_port()
    while gradio_port == java_port:
        gradio_port = get_unused_port()

    with gr.Blocks(title="Exam & Test Score Analyzer") as demo:
        gr.HTML(
            '<iframe src="/score-app" title="Exam &amp; Test Score Analyzer" '
            'style="width: 100%; height: 920px; border: none;"></iframe>'
        )

    print(f"Launching Gradio on 0.0.0.0:{gradio_port} (proxying Java on 127.0.0.1:{java_port})")
    demo.launch(
        server_name="0.0.0.0",
        server_port=gradio_port,
        prevent_thread_lock=True,
    )
    attach_proxy_routes(demo, java_port)

    try:
        while java_proc.poll() is None:
            time.sleep(1)
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
