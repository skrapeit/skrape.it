"""Run the packaged binaries with a disposable source. No external service or trust changes."""
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import signal
import socket
import ssl
import subprocess
import sys
import tempfile
import threading

QUOTE = Path(sys.argv[3]).read_bytes()
PUBLIC, FIXTURE = sys.argv[1:3]
SECRET = "never-echo-this"
REQUESTS = []
CANCEL = threading.Event()
CLOSED = threading.Event()
TIMED_OUT = threading.Event()
RULES = b"User-agent: *\nDisallow: /hidden\n"
ORDERED = "?a=1&b=2&a=3&flag&flag"
ENV = dict(os.environ, NO_PROXY="*", no_proxy="*", http_proxy="http://127.0.0.1:1")
ENV.pop("SKRAPE_FIXTURE_CA", None)


class Shop(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send(self, body=b"", status=200, location=None, encoding="utf-8", extra=0):
        self.send_response(status)
        self.send_header("Content-Length", str(len(body) + extra))
        self.send_header("Content-Type", "text/html; charset=" + encoding)
        if location:
            self.send_header("Location", location)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        REQUESTS.append((self.path, self.headers["User-Agent"], self.headers["Host"]))
        path = self.path.partition("?")[0]
        if path == "/robots.txt":
            self.send(RULES)
        elif path == "/start":
            self.send(status=302, location="quote?secret=" + SECRET)
        elif path == "/denied":
            self.send(status=307, location=self.server.forbidden)
        elif path == "/policy":
            self.send(status=308, location="/hidden")
        elif path == "/fragment":
            self.send(status=302, location="#details")
        elif path == "/ordered":
            self.send(status=303, location="/quote" + ORDERED)
        elif path == "/latin":
            self.send(b'<span id="price">5 Pf\xfcnd</span>', encoding="iso-8859-1")
        elif path == "/loop":
            self.send(status=301, location="/loop")
        elif path == "/error":
            self.send(QUOTE, 429)
        elif path == "/partial":
            self.send(QUOTE, 206)
        elif path == "/short":
            self.send(QUOTE, extra=5)
        elif path == "/limit":
            self.send(QUOTE.ljust(1024 * 1024 + 1))
        elif path == "/exact":
            self.send(QUOTE.ljust(1024 * 1024))
        elif path == "/large":
            self.send(b"x" * (4 * 1024 * 1024 + 1))
        elif path in ("/cancel", "/timeout"):
            if path == "/cancel":
                CANCEL.set()
            disconnected = CLOSED if path == "/cancel" else TIMED_OUT
            self.connection.settimeout(15)
            try:
                if not self.connection.recv(1):
                    disconnected.set()
            except ConnectionResetError:
                disconnected.set()
        elif path == "/quote":
            self.send(QUOTE)
        else:
            self.send(status=404)


def invoke(binary, *args, exit_code=0, data=b""):
    proc = subprocess.run([binary, *args], input=data, capture_output=True, timeout=32, env=ENV)
    assert SECRET.encode() not in proc.stdout + proc.stderr
    assert proc.returncode == exit_code, (args, proc.returncode, proc.stdout[:300], proc.stderr[:300])
    if exit_code == 2:
        assert not proc.stdout
        diagnostic = json.loads(proc.stderr)
        if "--url" in args and "--allow-network" not in args and diagnostic["code"] == "DENIED":
            assert "--allow-network" in diagnostic["hint"] and "approved origin" in diagnostic["hint"]
        return diagnostic["code"]
    if not exit_code:
        assert not proc.stderr, proc.stderr[:300]
    return json.loads(proc.stdout)


def checks(origin):
    global RULES
    flags = ["extract", "--css", "#price"]
    get = [*flags, "--allow-network", "--url"]
    for binary in (PUBLIC, FIXTURE):
        assert invoke(binary, "capabilities")["network"]
        assert invoke(binary, *flags, "--url", origin, exit_code=2) == "DENIED"
        assert invoke(binary, *get, origin, "-", exit_code=2) == "INVALID_INPUT"
        assert invoke(binary, *get, origin, "--base-url", origin, exit_code=2) == "INVALID_INPUT"
        assert invoke(binary, "extract", "--css", "[", "--allow-network", "--url", origin,
                      exit_code=2) == "INVALID_CSS"
        for url in ("file:///etc/hosts", "http://localhost/", "http://127.0.0.1", "http://[::1]",
                    "http://10.3.2.1", "http://169.254.169.254", "http://2130706433",
                    "http://user:" + SECRET + "@offer.invalid/", "http://user@offer.invalid:8080/"):
            assert invoke(binary, *get, url, exit_code=2) == "DENIED"
    assert invoke(PUBLIC, *get, origin, exit_code=2) == "DENIED"

    # Re-evaluating a saved page and resolving links never loads a remote URL.
    local = invoke(FIXTURE, *flags, "--base-url", origin, data=QUOTE)["results"][0]
    assert local["rows"] == [{"value": "19.95"}] and "capture" not in local
    assert invoke(FIXTURE, "replay", origin, exit_code=2) == "INVALID_INPUT"
    with tempfile.TemporaryDirectory() as existing:
        assert invoke(FIXTURE, *get, origin + "/quote", "--save", existing, exit_code=2) == "DENIED"
        retry = Path(existing) / "retry"
        assert invoke(FIXTURE, *get, "http://localhost/", "--save", retry, exit_code=2) == "DENIED"
        assert not retry.exists()
        invoke(FIXTURE, *flags, "--save", retry, data=QUOTE)
        assert (retry / "manifest.json").is_file()
    assert not REQUESTS

    def fetch(page, paths, error=None):
        REQUESTS.clear()
        record = invoke(FIXTURE, *get, origin + page, exit_code=4 if error else 0)["results"][0]
        assert [x[0] for x in REQUESTS] == ["/robots.txt", *paths], REQUESTS
        assert all(agent == "SkrapeIt/0.2" and host == origin[7:] for _, agent, host in REQUESTS)
        capture = record["capture"]
        assert capture["requests"] == len(REQUESTS) and capture["capturedAt"].endswith("Z")
        if error:
            assert record["status"] == "failed" and record["coverage"] == "partial"
            assert not record["rows"] and capture["sha256"] is None
            assert capture["reason"] == error, capture
        return record

    start = "/start?key=" + SECRET
    result = fetch(start, [start, "/quote?secret=" + SECRET])
    assert result["rows"] == local["rows"]
    info = result["capture"]
    assert info["requestedUrl"] == origin + "/start" and info["finalUrl"] == origin + "/quote"
    assert info["status"] == 200 and info["sha256"] == hashlib.sha256(QUOTE).hexdigest()
    with tempfile.TemporaryDirectory() as root:
        saved = Path(root) / "run"
        original = invoke(FIXTURE, *get, origin + start, "--save", saved, "--save-inputs")
        requests_before_replay = len(REQUESTS)
        assert all(SECRET.encode() not in file.read_bytes() for file in saved.iterdir())
        assert invoke(FIXTURE, "replay", saved, "--offline") == original
        assert invoke(PUBLIC, "replay", saved) == original
        (saved / "page-0.html").unlink()
        assert invoke(FIXTURE, "replay", saved, exit_code=2) == "INPUT_MISSING"
        assert len(REQUESTS) == requests_before_replay
    fetch("/ordered" + ORDERED, ["/ordered" + ORDERED, "/quote" + ORDERED])
    failed = invoke(FIXTURE, *get, "http://unresolved.invalid/", exit_code=4)["results"][0]["capture"]
    assert failed["requests"] == 0 and failed["reason"] == "TRANSPORT" and failed["status"] is None
    latin = fetch("/latin", ["/latin"])
    assert latin["capture"]["encoding"] == "ISO-8859-1" and latin["rows"] == [{"value": "5 Pfünd"}]
    fetch("/hidden", [], "ROBOTS")
    denied = fetch("/policy", ["/policy"], "ROBOTS")["capture"]
    assert denied["status"] == 308 and denied["finalUrl"] == origin + "/policy"
    fetch("/fragment", ["/fragment"], "REDIRECT")
    fetch("/denied", ["/denied"], "REDIRECT")
    fetch("/loop", ["/loop"] * 4, "LIMIT_REACHED")
    assert fetch("/error", ["/error"], "HTTP_STATUS")["capture"]["status"] == 429
    fetch("/partial", ["/partial"], "INCOMPLETE_INPUT")
    fetch("/short", ["/short"], "TRANSPORT")
    assert fetch("/exact", ["/exact"])["rows"] == local["rows"]
    fetch("/limit", ["/limit"], "LIMIT_REACHED")
    fetch("/large", ["/large"], "LIMIT_REACHED")
    fetch("/timeout", ["/timeout"], "TIMEOUT")
    assert TIMED_OUT.wait(3)
    RULES = ("User-agent: *\nDisallow: /quote" + ORDERED + "$\n").encode()
    fetch("/quote" + ORDERED, [], "ROBOTS")
    RULES = b"User-agent: SkrapeIt\nDisallow: /quo*\n"
    fetch("/quote", [], "ROBOTS")

    with subprocess.Popen([FIXTURE, *get, origin + "/cancel"], env=ENV, stdout=subprocess.PIPE) as proc:
        try:
            assert CANCEL.wait(10)
            proc.send_signal(signal.SIGINT)
            assert proc.wait(5) in (130, -signal.SIGINT) and not proc.stdout.read()
            assert CLOSED.wait(5)
        finally:
            if proc.poll() is None:
                proc.kill()


def check_tls(directory):
    cert, key = directory / "cert.pem", directory / "key.pem"
    config = directory / "tls.cnf"
    config.write_text(
        "[req]\ndistinguished_name=subject\nx509_extensions=ext\n[subject]\n[ext]\n"
        "subjectAltName=DNS:offer.invalid\nbasicConstraints=critical,CA:TRUE\n"
    )
    subprocess.run(["openssl", "req", "-x509", "-nodes", "-newkey", "rsa:2048", "-days", "1",
                    "-config", config, "-subj", "/CN=offer.invalid", "-keyout", key, "-out", cert],
                   check=True, stderr=subprocess.PIPE)
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.load_cert_chain(cert, key)
    with ThreadingHTTPServer(("127.0.0.1", 0), Shop) as shop:
        shop.socket = tls.wrap_socket(shop.socket, server_side=True)
        threading.Thread(target=shop.serve_forever, daemon=True).start()
        args = ["extract", "--css", "#price", "--allow-network", "--url",
                f"https://offer.invalid:{shop.server_port}/quote"]
        record = invoke(FIXTURE, *args, exit_code=4)["results"][0]
        assert record["capture"]["reason"] == "TRANSPORT" and not REQUESTS
        ENV["SKRAPE_FIXTURE_CA"] = str(cert)
        assert invoke(FIXTURE, *args)["results"][0]["rows"] == [{"value": "19.95"}]
        assert [x[0] for x in REQUESTS] == ["/robots.txt", "/quote"]
        REQUESTS.clear()
        ENV.pop("SKRAPE_FIXTURE_CA")


with tempfile.TemporaryDirectory() as temp:
    check_tls(Path(temp))
with ThreadingHTTPServer(("127.0.0.1", 0), Shop) as shop, socket.socket() as blocked:
    blocked.bind(("127.0.0.1", 0))
    blocked.listen()
    shop.forbidden = f"http://offer.invalid:{blocked.getsockname()[1]}/blocked"
    threading.Thread(target=shop.serve_forever, daemon=True).start()
    checks(f"http://offer.invalid:{shop.server_port}")
    blocked.setblocking(False)
    try:
        blocked.accept()
    except BlockingIOError:
        pass
    else:
        raise AssertionError("Cross-origin connection")
print("HTTP grants, source rules, redirects, encoding, identity, limits and cancellation passed")
