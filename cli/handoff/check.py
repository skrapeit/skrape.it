"""Qualify one explicitly supplied browser and the native skrape executable against loopback."""

import argparse
from hashlib import sha256
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from threading import Thread
from typing import NamedTuple


class Browser(NamedTuple):
    version: str
    version_flag: str = "--version"
    wait: str = "--wait-selector"
    flags: tuple = ()
    fetch_flags: tuple = ()


BROWSERS = {
    "moli": Browser("1.1.34"),
    "lightpanda": Browser("1.0.8", "version", fetch_flags=("--ca-cert", "/etc/ssl/cert.pem") if sys.platform == "darwin" else ()),
    "obscura": Browser("0.3.0", wait="--selector", flags=("--allow-private-network",)),
}
SELECTOR = "main .now"
READY = "#ready"


class Fixture(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != "/phone":
            self.send_error(404)
            return
        self.server.navigations += 1
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(self.server.html)))
        self.end_headers()
        self.wfile.write(self.server.html)

    def log_message(self, *args):
        pass


def render(name, browser, directory, html):
    env = {"HOME": str(directory), "TMPDIR": str(directory), "PATH": "/nonexistent",
           "LIGHTPANDA_DISABLE_TELEMETRY": "true"}
    config = BROWSERS[name]
    check = subprocess.run([browser, config.version_flag], capture_output=True, timeout=10, env=env, check=True)
    if config.version not in check.stdout.decode().split():
        raise ValueError(f"expected {name} {config.version}")
    # This fixture always constructs its own loopback URL and never accepts a caller's URL.
    with HTTPServer(("127.0.0.1", 0), Fixture) as server:
        server.navigations = 0
        server.html = html
        url = f"http://127.0.0.1:{server.server_port}/phone"
        thread = Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            result = subprocess.run(
                [browser, *config.flags, "fetch", "--dump", "html", *config.fetch_flags, config.wait, READY, url],
                cwd=directory, env=env, capture_output=True, timeout=20, check=True,
            )
        finally:
            server.shutdown()
            thread.join()
        assert server.navigations == 1
    return handoff(name, result)


def handoff(name, result):
    result.check_returncode()
    # These are the exact markers for this fixture and the three qualified versions.
    page = result.stdout
    if not 0 < len(page) <= 1024 * 1024 or not page.rstrip().endswith(b"</body></html>"):
        raise ValueError("incomplete document")
    if b'<span id="ready"' not in page.partition(b"</main>")[0]:
        raise ValueError("missing ready offer")
    # The browser only returned HTML. Never guess the final URL, status or capture time.
    return result.stdout, {
        "handoffVersion": 1, "kind": "supplied", "upstreamExit": result.returncode, "complete": True,
        "renderer": name, "rendererVersion": BROWSERS[name].version, "sha256": sha256(result.stdout).hexdigest(),
        "finalUrl": None, "status": None, "capturedAt": None,
    }


def exercise(binary, name, browser, amount):
    markup = Path(__file__).with_name("page.html").read_bytes().replace(b"49900", str(amount).encode())
    with TemporaryDirectory() as temp:
        directory = Path(temp).resolve()

        def run(*args, data=b"", status=0):
            process = subprocess.run([binary, *args], input=data, capture_output=True, timeout=10, cwd=directory)
            assert process.returncode == status, (process.returncode, process.stderr[:128])
            return json.loads(process.stdout)

        command = ["extract", "-", "--css", SELECTOR, "--attr", "data-eur-cents", "--type", "uint"]
        raw = run(*command, data=markup, status=3)
        assert not raw["results"][0]["rows"]
        rendered, metadata = render(name, browser, directory, markup)
        for broken in (rendered.partition(b"</main>")[0], rendered.replace(b'id="ready"', b'id="pending"')):
            try:
                handoff(name, subprocess.CompletedProcess([], 0, stdout=broken))
            except ValueError:
                continue
            raise AssertionError("accepted an incomplete dump with exit 0")
        # The HTTP service is already gone before extraction or replay.
        expected = [{"value": amount}]
        assert run(*command, data=rendered)["results"][0]["rows"] == expected
        (directory / "capture.json").write_text(json.dumps(metadata))
        report = run(*command, "--handoff", "capture.json", "--save", "saved", "--save-inputs", data=rendered)
        assert report["results"][0]["rows"] == expected
        assert report["results"][0]["capture"] == metadata
        assert report == run("replay", "saved", "--offline")
        print(name, BROWSERS[name].version, amount, "one navigation, raw unresolved, capture and replay passed")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("binary", type=Path)
    parser.add_argument("name", choices=BROWSERS)
    parser.add_argument("browser", type=Path)
    args = parser.parse_args()
    for price in (49900, 52900, 47900):
        exercise(args.binary.resolve(), args.name, args.browser.resolve(), price)
