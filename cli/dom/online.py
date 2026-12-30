"""Exercise the combined worker and single-origin HTTP grant against one local shop."""

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
from tempfile import TemporaryDirectory
from threading import Event, Thread
from time import sleep

FIXTURES = Path(__file__).resolve().parent
PRICE = ["--css", "#offer", "--type", "uint", "--attr", "data-eur-cents"]
PLAN = ["--plan", FIXTURES / "shop-b.json", "--param", "region=DE"]
BASE = ["extract", "--engine", "dom", *PRICE]
OFFER = (FIXTURES / "shop-b.html").read_text().replace(
    'offer.setAttribute("data-eur-cents", "48900");',
    """fetch('/cart/quote').then(r => r.text()).then(value => {
          offer.setAttribute('data-eur-cents', value);
          offer.setAttribute('data-ready', 'yes');
        });""",
).replace('offer.setAttribute("data-ready", "yes");', '')
RULES = "/robots.txt"
REQUESTS = []
BLOCKED = Event()
DONE = Event()
DEADLINE = Event()
STALE = ("/focus-change", "/remove", "/fill-move", "/page-fill", "/timed")


def job_rpc(server):
    next_id = 1

    def request(method, params, notify=False):
        nonlocal next_id
        frame = {"jsonrpc": "2.0", "method": method, "params": params}
        if not notify:
            frame["id"] = next_id
            next_id += 1
        data = json.dumps(frame, separators=(",", ":")).encode() + b"\n"
        server.stdin.write(data)
        server.stdin.flush()
        if notify:
            return
        raw = server.stdout.readline()
        assert b"offer.invalid" not in raw and b"private-marker" not in raw, raw[:200]
        if method == "tools/call":
            print(params["name"], "request bytes", len(data), "response bytes", len(raw))
        reply = json.loads(raw)
        assert reply["id"] == frame["id"]
        return reply["result"]

    request("initialize", {"protocolVersion": "2025-11-25", "capabilities": {},
                           "clientInfo": {"name": "fixture", "version": "1"}})
    request("notifications/initialized", {}, notify=True)
    return request


def stale_requests(path):
    return [(RULES, None), (path, None)] + ([("/other-form", None)] if path == "/fill-move" else [])


class Shop(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        REQUESTS.append((self.path, self.headers.get("Cookie")))
        if self.path == RULES:
            if DEADLINE.is_set():
                sleep(6)
            body = "User-agent: *\nDisallow: /hidden\n"
        elif self.path in ("/intercept", "/truncated"):
            target = "/hidden" if self.path == "/intercept" else "/partial"
            body = """<button id="next">Next</button><a id="bad" href="/unexpected">skip</a>
                      <script>
                        document.querySelector('#next').addEventListener('click', () => {
                          fetch('TARGET').catch(() => {});
                        });
                      </script>""".replace("TARGET", target)
        elif self.path == "/partial":
            self.send_response(206)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        elif self.path == "/large":
            body = "X" * (1024 * 1024 + 1)
        elif self.path == "/catalog":
            body = "<!--" + "x" * 100_000 + "-->" + OFFER
        elif self.path == "/expiry":
            sleep(6)
            body = '<a id="next" href="/pause">Next</a>'
        elif self.path == "/pause":
            sleep(4)
            body = '<a id="last" href="/waiting">Last</a>'
        elif self.path in ("/waiting", "/resource-timeout"):
            DONE.wait(10)
            return
        elif self.path == "/wait":
            body = """<button id="last">Next</button><script>
                      document.querySelector('#last').addEventListener('click', () => fetch('/resource-timeout'));
                      </script>"""
        elif self.path == "/navigation-timeout":
            body = '<a id="last" href="/resource-timeout">Next</a>'
        elif self.path in STALE or self.path == "/other-form":
            body = """<form><input id="region"></form>
                      <form action="/unexpected"><input id="other"></form>
                      <main id="offer" data-eur-cents="39900"></main>
                      <script>
                      const field = document.getElementById('region');
                      const other = document.getElementById('other');
                      other.addEventListener('keydown', () => fetch('/wrong-control'));
                      </script>"""
            handler = {
                "/focus-change": "other.focus()",
                "/fill-move": "location.href='/other-form'",
                "/remove": "field.remove()",
                "/page-fill": "Promise.resolve().then(() => fillControl(other, 'changed'))",
                "/other-form": None,
                "/timed": None,
            }[self.path]
            script = "fillControl(other, 'changed')" if handler is None else f"field.addEventListener('change', () => {{ {handler} }})"
            if self.path == "/timed":
                script = """other.addEventListener('input', () => fetch('/wrong-control'));
                            setTimeout(() => {
                              field.remove();
                              other.setAttribute('id', 'region');
                              other.focus();
                            }, 350)"""
            body += f"<script>{script}</script>"
        elif self.path in ("/shop", "/shop-b"):
            body = OFFER
        elif self.path == "/redirect":
            self.send_response(302)
            self.send_header("Location", "/hidden")
            self.end_headers()
            return
        elif self.path == "/cart/quote":
            body = "48900" if self.headers.get("Cookie") == "cart=42" else "0"
        elif self.path in ("/move", "/deny", "/cross", "/cycle", "/slow", "/bounce"):
            target = {"/move": "/cart/order", "/deny": "/hidden", "/cross": "http://other.invalid/private-marker",
                      "/cycle": "/loop", "/slow": "/stall", "/bounce": "/redirect"}[self.path]
            body = f'<a id="next" href="{target}">Next</a>'
        elif self.path == "/loop":
            body = '<script>location.href="/loop"</script>'
        elif self.path == "/cart/order":
            body = """<button id="finish">Buy</button><main id="offer" data-eur-cents="39900"></main>
                      <script>
                        document.querySelector('#finish').addEventListener('click', () => {
                          document.querySelector('#offer').setAttribute('data-eur-cents', '49900');
                        });
                      </script>"""
        elif self.path == "/stall":
            BLOCKED.set()
            DONE.wait(10)
            return
        else:
            self.send_error(404)
            return
        data = body.encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Content-Type", "text/html; charset=utf-8")
        if self.path in ("/move", "/shop", "/catalog"):
            self.send_header("Set-Cookie", "cart=42; HttpOnly; Path=/cart")
        if self.path == "/shop-b":
            self.send_header("Set-Cookie", "cart=73; HttpOnly; Path=/cart")
        self.end_headers()
        self.wfile.write(data)


def invoke(host, *args, status=0):
    result = subprocess.run([host, *args], input=b"", capture_output=True, timeout=25)
    assert result.returncode == status, (args, result.returncode, result.stderr[:300])
    assert b"private-marker" not in result.stderr + result.stdout
    assert b"cart=42" not in result.stderr + result.stdout
    if status == 2:
        assert not result.stdout
        return json.loads(result.stderr)["code"]
    return json.loads(result.stdout)


def exercise(host, root, origin):
    def url(path):
        return [*BASE, "--url", origin + path, "--allow-network"]

    assert invoke(host, "capabilities")["dom"]["network"]
    assert invoke(host, *BASE, "--url", origin + "/shop", status=2) == "DENIED"
    assert invoke(host, *url("/shop"), "--step", "click:.many", status=2) == "INVALID_CSS"
    assert not REQUESTS
    for path in STALE:
        REQUESTS.clear()
        rejected = invoke(host, *url(path), "--step", "fill:#region=region", "--param", "region=DE",
                          "--step", "enter", status=4)["results"][0]
        issue = rejected["diagnostics"][0]
        assert issue["code"] == "ACTION_UNCERTAIN" and issue["step"] == 2, rejected
        assert issue["lastObservation"]["step"] == 1
        assert REQUESTS == stale_requests(path), REQUESTS
    REQUESTS.clear()
    saved = root / "saved"
    report = invoke(host, *url("/shop"), *PLAN, "--save", saved, "--save-inputs")
    result = report["results"][0]
    assert result["rows"] == [{"value": 48900}]
    assert result["capture"]["requests"] == 3 and result["capture"]["finalUrl"] == origin + "/shop"
    assert REQUESTS == [(RULES, None), ("/shop", None), ("/cart/quote", "cart=42")]
    assert not any(b"cart=42" in f.read_bytes() for f in saved.iterdir())

    REQUESTS.clear()
    flags = ["--step", "fill:#region=region", "--param", "region=DE", "--step", "enter",
             "--step", "click:#black", "--step", "wait:#offer[data-ready=yes]",
             "--step", "assert:#offer[data-sku=BLACK-256-X1][data-region=DE]"]
    repeated = invoke(host, *url("/shop"), *flags)["results"][0]
    assert repeated["rows"] == result["rows"] and repeated["capture"]["sha256"] == result["capture"]["sha256"]
    assert REQUESTS == [(RULES, None), ("/shop", None), ("/cart/quote", "cart=42")]
    REQUESTS.clear()
    changed = invoke(host, *url("/move"), "--step", "click:#next", "--step", "click:#finish",
                     "--step", "assert:#offer[data-eur-cents=49900]")["results"][0]
    assert changed["rows"] == [{"value": 49900}]
    assert changed["capture"]["finalUrl"] == origin + "/cart/order"
    assert REQUESTS == [(RULES, None), ("/move", None), ("/cart/order", "cart=42")]

    REQUESTS.clear()
    check = invoke(host, *url("/move"), "--step", "click:#next", "--step", "assert:#missing", status=4)
    assert check["results"][0]["capture"]["finalUrl"] == origin + "/cart/order"
    assert check["results"][0]["diagnostics"][0]["step"] == 2

    REQUESTS.clear()
    assert invoke(host, *url("/catalog"), *PLAN)["results"][0]["rows"] == result["rows"]
    assert REQUESTS == [(RULES, None), ("/catalog", None), ("/cart/quote", "cart=42")]
    for path, error in (("/partial", "INCOMPLETE_INPUT"), ("/large", "LIMIT_REACHED")):
        failure = invoke(host, *url(path), status=4)["results"][0]
        assert failure["diagnostics"][0]["code"] == error and failure["capture"]["reason"] == error
    hidden = invoke(host, *url("/hidden"), status=4)["results"][0]
    assert hidden["capture"]["reason"] == "ROBOTS" and hidden["capture"]["status"] is None

    for path, error in (("/intercept", "ROBOTS"), ("/truncated", "INCOMPLETE_INPUT")):
        REQUESTS.clear()
        rejected = invoke(host, *url(path), "--step", "click:#next", "--step", "click:#bad", status=4)["results"][0]
        assert rejected["diagnostics"][0]["step"] == 1 and rejected["capture"]["reason"] == error, rejected
        assert REQUESTS == [(RULES, None), (path, None)] + ([("/partial", None)] if path == "/truncated" else [])

    for path in ("/deny", "/cross", "/cycle", "/bounce"):
        REQUESTS.clear()
        failed = invoke(host, *url(path), "--step", "click:#next", status=4)["results"][0]
        assert failed["diagnostics"][0]["step"] == 1 and not failed["rows"]
        assert failed["diagnostics"][0]["code"] == "ACTION_UNCERTAIN"
        expected = [(RULES, None), (path, None)]
        if path == "/bounce":
            expected.append(("/redirect", None))
        if path == "/cycle":
            expected += [("/loop", None)] * 3
            assert failed["capture"]["reason"] == "LIMIT_REACHED"
        assert REQUESTS == expected, REQUESTS

    # Exercise both the worker exchange and the outer deadline, which starts before robots.
    for path, first in (("/wait", "assert:#last"), ("/navigation-timeout", "assert:#last"),
                        ("/expiry", "click:#next")):
        if path == "/expiry":
            DEADLINE.set()
        archive = root / path[1:]
        expired = invoke(host, *url(path), "--step", first, "--step", "click:#last",
                         "--save", archive, "--save-inputs", status=4)["results"][0]
        DEADLINE.clear()
        issue = expired["diagnostics"][0]
        assert expired["capture"]["reason"] == "TIMEOUT" and issue["code"] == "ACTION_UNCERTAIN", expired
        assert issue["step"] == 2 and issue["lastObservation"]["step"] == 1
        assert json.loads((archive / "checkpoints-0.json").read_text())["observations"] == [issue["lastObservation"]]

    REQUESTS.clear()
    with subprocess.Popen([host, *url("/slow"), "--step", "click:#next"],
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE) as process:
        try:
            assert BLOCKED.wait(8)
            process.send_signal(signal.SIGINT)
            assert process.communicate(timeout=5) == (b"", b"")
            assert process.returncode == 130
        finally:
            DONE.set()
            if process.poll() is None:
                process.kill()
    assert REQUESTS == [(RULES, None), ("/slow", None), ("/stall", None)]
    return report


if __name__ == "__main__":
    host = Path(sys.argv[1]).resolve()
    os.environ.update(NO_PROXY="*", no_proxy="*")
    with TemporaryDirectory() as work:
        root = Path(work).resolve()
        with ThreadingHTTPServer(("127.0.0.1", 0), Shop) as service:
            origin = f"http://offer.invalid:{service.server_port}"
            if len(sys.argv) > 2:
                assert invoke(sys.argv[2], *BASE, "--url", origin + "/shop", "--allow-network", status=2) == "DENIED"
            thread = Thread(target=service.serve_forever, daemon=True)
            thread.start()
            try:
                first = exercise(host, root, origin)
            finally:
                service.shutdown()
                thread.join()
        assert invoke(host, "replay", root / "saved", "--offline") == first
    print("Quote, scoped cookies, navigation, denial, limits, cancellation and offline replay passed")
