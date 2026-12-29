"""Run one staged HTTP consumer against fresh, loopback-only HTTP and TLS servers."""
from collections import Counter
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import socket
import ssl
import subprocess
import sys
import tempfile
from threading import Event, Thread
from time import sleep

LIMIT = 4 * 1024 * 1024
# Leave 1.5 s for the second request to reach the server under the shared 4 s deadline.
REDIRECT_HOP_SECONDS = 2.5
CREDENTIALS = {
    "Authorization": "Bearer fixture",
    "Proxy-Authorization": "Basic dGVzdDp0ZXN0",
    "Cookie": "cart=42",
}
requests = Counter()
started = Event()
disconnected = {path: Event() for path in ("/cancel", "/slow")}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def handle(self):
        try:
            super().handle()
        except (BrokenPipeError, ConnectionResetError):
            # The default client must abort the untrusted TLS connection.
            if not isinstance(self.connection, ssl.SSLSocket) and self.path != "/late":
                raise

    def send(self, body=b"", status=200, **headers):
        self.send_response(status)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Connection", "close")
        for key, value in headers.items():
            self.send_header(key.replace("_", "-"), value)
        self.end_headers()
        self.wfile.write(body)

    def await_disconnect(self):
        self.connection.settimeout(8)
        try:
            if self.connection.recv(1):
                return
        except ConnectionResetError:
            pass
        except TimeoutError:
            return
        disconnected[self.path].set()

    def do_GET(self):
        requests[self.path] += 1
        if self.path == "/blocked":
            self.send(status=302, Location=self.server.blocked)
        elif self.path == "/protocol":
            self.send(status=302, Location=self.server.blocked.replace("http://", "ftp://"))
        elif self.path in ("/loop", "/redirect"):
            self.send(status=302, Location="/loop" if self.path == "/loop" else "/quote")
        elif self.path.startswith("/chain/"):
            codes = [301, 302, 303, 307, 308]
            index = int(self.path.rsplit("/", 1)[1])
            if index == len(codes):
                self.send(b"complete")
            else:
                self.send(b"next", codes[index], Location=str(index + 1))
        elif self.path == "/private":
            if any(self.headers.get(name) != value for name, value in CREDENTIALS.items()):
                self.send(status=400)
            else:
                self.send(status=302, Location=self.server.other)
        elif self.path == "/guest":
            leaked = any(name in self.headers for name in CREDENTIALS)
            self.send(b"leaked" if leaked else b"guest")
        elif self.path == "/deadline":
            sleep(REDIRECT_HOP_SECONDS)
            self.send(status=302, Location="/late")
        elif self.path == "/late":
            sleep(REDIRECT_HOP_SECONDS)
            self.send(b"late")
        elif self.path == "/quote":
            self.send("Grüße".encode("latin-1"), 418, Content_Type="text/plain; charset=ISO-8859-1",
                      Set_Cookie="cart=42; HttpOnly", X_Trace="quote")
        elif self.path == "/send":
            self.send(self.headers.get("Cookie", "none").encode())
        elif self.path == "/started":
            self.send(b"yes" if started.is_set() else b"no")
        elif self.path == "/slow":
            self.await_disconnect()
        elif self.path == "/truncated":
            self.send_response(200)
            self.send_header("Content-Length", "100")
            self.end_headers()
            self.wfile.write(b"incomplete")
        elif self.path in ("/healthy", "/worker"):
            self.send(b"ok")
        elif self.path == "/trusted" and isinstance(self.connection, ssl.SSLSocket):
            self.send(b"verified")
        elif self.path == "/limit":
            self.send(b"x" * LIMIT, Content_Type="application/octet-stream")
        elif self.path == "/overflow":
            # No Content-Length. Detect truncating at the limit instead of enforcing it.
            self.send_response(200)
            self.end_headers()
            self.wfile.write(b"x" * (LIMIT + 1))
        else:
            self.send(status=404)

    def do_POST(self):
        requests[self.path] += 1
        if self.rfile.read(int(self.headers.get("Content-Length", "0"))) != b"data":
            self.send(status=400)
        elif self.path == "/rejected":
            self.send(status=503, Retry_After="0")
        elif self.path == "/create":
            self.send(b"created", 201)
        elif self.path == "/cancel":
            started.set()
            self.await_disconnect()
        elif self.path != "/fail":
            self.send(status=404)
        # /fail accepts the mutation and drops the socket before sending a response.


def certificate(directory):
    def openssl(*command):
        result = subprocess.run(["openssl", *command], cwd=directory, stderr=subprocess.PIPE)
        if result.returncode:
            raise RuntimeError(result.stderr.decode())

    rsa = ["-newkey", "rsa:2048", "-nodes", "-sha256"]
    (directory / "root.cnf").write_text(
        "[req]\ndistinguished_name=subject\nx509_extensions=ca\n[subject]\n"
        "[ca]\nbasicConstraints=critical,CA:TRUE\nkeyUsage=critical,keyCertSign,cRLSign\n"
    )
    openssl("req", "-x509", *rsa, "-days", "1", "-subj", "/CN=HTTP test root", "-keyout", "root.key",
            "-out", "root.pem", "-config", "root.cnf")
    openssl("x509", "-in", "root.pem", "-outform", "DER", "-out", "root.der")
    openssl("req", "-new", *rsa, "-subj", "/CN=127.0.0.1", "-keyout", "server.key", "-out", "server.csr")
    (directory / "extensions").write_text("subjectAltName=IP:127.0.0.1\nextendedKeyUsage=serverAuth\n")
    openssl("x509", "-req", "-in", "server.csr", "-days", "1", "-sha256", "-CA", "root.pem",
            "-CAkey", "root.key", "-CAcreateserial", "-out", "server.pem", "-extfile", "extensions")
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(directory / "server.pem", directory / "server.key")
    return context


def run(directory):
    local = ("127.0.0.1", 0)
    with ThreadingHTTPServer(local, Handler) as http, ThreadingHTTPServer(local, Handler) as tls, \
            ThreadingHTTPServer(local, Handler) as other, socket.socket() as blocked:
        blocked.bind(local)
        blocked.listen()
        http.blocked = f"http://127.0.0.1:{blocked.getsockname()[1]}/forbidden"
        http.other = f"http://127.0.0.1:{other.server_port}/guest"
        tls.socket = certificate(directory).wrap_socket(tls.socket, server_side=True)
        for server in (http, tls, other):
            Thread(target=server.serve_forever, daemon=True).start()
        origins = [f"http://127.0.0.1:{http.server_port}", f"https://127.0.0.1:{tls.server_port}"]
        subprocess.run([*sys.argv[1:], *origins, directory], timeout=60, check=True,
                       env={**os.environ, "no_proxy": "127.0.0.1", "NO_PROXY": "127.0.0.1"})
        blocked.setblocking(False)
        try:
            blocked.accept()
        except BlockingIOError:
            pass
        else:
            raise RuntimeError("The forbidden redirect established a connection")
        for path, event in disconnected.items():
            if not event.wait(1):
                raise RuntimeError(f"Leaked connection on {path}")
        requests.pop("/started", None)
        expected = Counter({path: 1 for path in (
            "/blocked", "/quote", "/create", "/cancel", "/slow",
            "/trusted", "/rejected", "/truncated",
        )})
        expected.update({"/redirect": 2, "/send": 2, "/loop": 20, "/fail": 8, "/healthy": 11, "/limit": 2, "/overflow": 2})
        expected.update(f"/chain/{i}" for i in range(6))
        if sys.argv[1] != "java":
            expected.update(["/protocol", "/private", "/guest", "/deadline", "/late"])
            if sys.platform == "linux":
                expected["/worker"] = 32
        if requests != expected:
            raise RuntimeError(f"Expected {expected}, got {requests}")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as temp:
        run(Path(temp))
