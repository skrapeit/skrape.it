"""A fresh loopback shop per process. Count every request, including uncertain actions."""
from base64 import b64encode
from collections import Counter
from hashlib import sha256
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import socket
import subprocess
import sys
from threading import Event, Thread
from time import sleep

QUOTE = Path(__file__).with_name("quote.html").read_bytes()
SCRIPT = b"""
    if (!document.cookie) {
        setTimeout(() => {
            const price = document.createElement('span')
            price.id = 'price'
            price.textContent = '19.95'
            document.querySelector('main').appendChild(price)
        }, 375) // Only the pending wait after navigation advances past 250 ms.
    }
"""
INTEGRITY = "sha256-" + b64encode(sha256(SCRIPT).digest()).decode()
requests = Counter()
started = Event()
disconnected = Event()


class Shop(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send(self, body=b"", status=200, mime="text/html", **headers):
        self.send_response(status)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Connection", "close")
        for key, value in headers.items():
            self.send_header(key.replace("_", "-"), value)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        requests[self.path] += 1
        expected = "cart=42" if self.path.startswith("/cart/") else None
        if self.headers.get("Cookie") != expected:
            requests["unexpected_cookie"] += 1
            self.send(status=403)
        elif self.path == "/quote":
            self.send(QUOTE)
        elif self.path == "/start":
            self.send(status=302, Location="/cart/offer", Set_Cookie="cart=42; HttpOnly; Path=/cart")
        elif self.path == "/cart/offer":
            self.send(b'<a id="choose" href="/cart/order">Order</a>')
        elif self.path == "/cart/order":
            html = f'<main></main><script src="/cart/script" integrity="{INTEGRITY}"></script>'
            self.send(html.encode(), Content_Security_Policy="script-src 'self'")
        elif self.path == "/cart/script":
            self.send(status=302, Location="/quote.js")
        elif self.path == "/quote.js":
            self.send(SCRIPT, mime="text/javascript")
        elif self.path == "/shield":
            self.send(b'<script src="/denied.js"></script>')
        elif self.path in ("/denied", "/denied.js"):
            self.send(status=302, Location=self.server.blocked)
        elif self.path == "/deadline":
            sleep(2.5)
            self.send(b'<script src="/late.js"></script>')
        elif self.path == "/late.js":
            sleep(2.5)
            try:
                self.send(b"document.title='too late'", mime="text/javascript")
            except (BrokenPipeError, ConnectionResetError):
                pass
        elif self.path in ("/cancel", "/fail"):
            path = "/apply" if self.path == "/cancel" else "/drop"
            html = f"""<button id="submit">Submit</button><script>
                document.querySelector('#submit').onclick = () => fetch('{path}', {{method:'POST', body:'buy'}})
            </script>"""
            self.send(html.encode())
        elif self.path == "/started":
            self.send(b"yes" if started.wait(10) else b"no")
        else:
            self.send(status=404)

    def do_POST(self):
        requests[self.path] += 1
        if self.rfile.read(int(self.headers.get("Content-Length", "0"))) != b"buy":
            requests["unexpected_body"] += 1
            self.send(status=400)
        elif self.path == "/apply":
            started.set()
            self.connection.settimeout(8)
            try:
                if self.connection.recv(1):
                    return
            except ConnectionResetError:
                pass
            disconnected.set()
        # /drop accepts the action but disconnects without writing a response.


def run():
    local = ("127.0.0.1", 0)
    with ThreadingHTTPServer(local, Shop) as shop, socket.socket() as blocked:
        blocked.bind(local)
        blocked.listen()
        shop.blocked = f"http://127.0.0.1:{blocked.getsockname()[1]}/forbidden"
        Thread(target=shop.serve_forever, daemon=True).start()
        origin = f"http://127.0.0.1:{shop.server_port}"
        subprocess.run([*sys.argv[1:], origin], check=True, timeout=70,
                       env={**os.environ, "no_proxy": "127.0.0.1", "NO_PROXY": "127.0.0.1"})
        blocked.setblocking(False)
        try:
            blocked.accept()
        except BlockingIOError:
            pass
        else:
            raise RuntimeError("The forbidden destination received a connection")
        if not disconnected.wait(2):
            raise RuntimeError("The cancelled POST remained open")
        expected = Counter((
            "/quote", "/start", "/cart/offer", "/cart/order", "/cart/script", "/quote.js",
            "/denied", "/shield", "/denied.js", "/deadline", "/late.js",
            "/cancel", "/started", "/apply", "/fail", "/drop",
        ))
        if requests != expected:
            raise RuntimeError(f"Expected {expected}, got {requests}")


if __name__ == "__main__":
    run()
