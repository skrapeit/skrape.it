"""A host-approved refresh over controlled HTTP. Only use the loopback test binary."""

from http.server import ThreadingHTTPServer
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
from tempfile import TemporaryDirectory
from threading import Event, Thread
from time import sleep

from online import FIXTURES, REQUESTS, RULES, Shop

DATA = FIXTURES / "fixtures"
if not DATA.exists():
    DATA = FIXTURES.parent / "examples/four-shops/fixtures"

sys.path.insert(0, str(DATA.parent))
from policy import overall

STARTED = Event()
RESUME = Event()
FORM = """<input id="region"><button id="choose">256 GB</button>
<script>
document.getElementById('choose').onclick = () => {
    const region = document.getElementById('region').value
    fetch('/quote').then(r => r.text()).then(value => {
        const node = document.getElementById('selected')
        node.querySelector('[itemprop=price]').textContent = value
        node.setAttribute('data-code', 'BLACK-256-X1')
        node.setAttribute('data-region', region)
        node.setAttribute('data-ready', 'yes')
    })
}
</script>"""
INITIAL = (DATA / "b-rendered.html").read_text().replace('data-region="DE"', '').replace(
    "BLACK-256-X1", "C128").replace("489.00", "399.00") + FORM
ARGS = {"job": "nova-x1", "jobVersion": 1, "require": {"source": "B", "field": "region", "value": "DE"}}
EXPECTED = [RULES, "/A", RULES, "/B", "/quote", RULES, "/C", RULES, "/D"]


class Sellers(Shop):
    d = "d.html"
    b = INITIAL

    def do_GET(self):
        if self.path == RULES:
            return super().do_GET()
        REQUESTS.append((self.path, self.headers.get("Cookie")))
        if self.path == "/quote":
            if self.b == "blocked":
                STARTED.set()
                RESUME.wait(10)
                return
            data = b"489.00"
        elif self.path == "/B":
            data = (INITIAL if self.b == "blocked" else self.b).encode()
        elif self.path == "/D" and not self.d:
            return self.send_error(503)
        else:
            name = {"/A": "a.html", "/C": "c.html", "/D": self.d}.get(self.path)
            if not name:
                return self.send_error(404)
            data = (DATA / name).read_bytes()
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.end_headers()
        self.wfile.write(data)


def requests(expected):
    assert [path for path, _ in REQUESTS] == expected, REQUESTS
    REQUESTS.clear()


def check(result):
    rows = result["results"]
    assert [row["source"] for row in rows] == list("ABCD")
    assert result["summary"]["requests"] == 9
    assert result["summary"]["freshness"] == "within_window"
    variant = rows[1]["rows"][0]
    assert variant["prices"] == ["489.00"] and variant["region"] == "DE" and variant["variant"] == "BLACK-256-X1"
    assert len(rows[3]["rows"][0]["prices"]) == 2 and overall(result) is None
    requests(EXPECTED)
    return [record["rows"] for record in rows]


def exercise(host, path, origin):
    job = DATA / "job.json"
    grant = {"grantVersion": 1, "job": ARGS["job"], "maxCalls": 4, "maxAgeSeconds": 60,
             "sources": {name: {"url": origin + "/" + name} for name in "ABCD"}}
    grant["sources"]["B"].update(plan={"planVersion": 1, "steps": [
        {"type": "fill", "selector": "#region", "parameter": "region"},
        {"type": "click", "selector": "#choose"},
        {"type": "wait", "selector": "#selected[data-ready=yes]"},
        {"type": "assert", "selector": "#selected[data-region=DE][data-code=BLACK-256-X1]"},
    ]}, parameters={"region": "DE"})
    approved = ["--sources", path, "--allow-network"]
    compact = [host, "run", job, "--compact", "--require-field", "B/region=DE"]

    def invoke(*args, code=0):
        response = subprocess.run([*compact, *args], input=b"", capture_output=True, timeout=30)
        assert response.returncode == code, (response.returncode, response.stderr, response.stdout[:800])
        assert b"offer.invalid" not in response.stdout + response.stderr
        return response

    for url in (origin + "/A", origin + "/D?private-marker", "file:///private", "http://127.0.0.1/"):
        grant["sources"]["D"]["url"] = url
        path.write_text(json.dumps(grant))
        invoke(*approved, code=2)
    grant["sources"]["D"]["url"] = origin + "/D"
    path.write_text(json.dumps(grant))
    invoke(*approved[:-1], code=2)
    invoke("--allow-network", code=2)
    requests([])
    step = grant["sources"]["B"]["plan"]["steps"][1]
    step["selector"] = "button"
    path.write_text(json.dumps(grant))
    issue = json.loads(invoke(*approved, code=2).stderr)
    assert issue["source"] == "B" and issue["pointer"] == "/sources/B/plan/steps/1/selector"
    step["selector"] = "#choose"
    path.write_text(json.dumps(grant))
    requests([])
    expected = check(json.loads(invoke(*approved).stdout))
    lines = [json.loads(line) for line in invoke(*approved, "--jsonl").stdout.splitlines()]
    assert check({"results": lines[:-1], "summary": lines[-1]}) == expected
    grant["maxAgeSeconds"] = 2
    path.write_text(json.dumps(grant))

    with subprocess.Popen([host, "mcp", "--job", job, *approved], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE) as server:
        def rpc(method, params, notify=False):
            frame = {"jsonrpc": "2.0", "method": method, "params": params}
            if not notify:
                frame["id"] = rpc.counter
                rpc.counter += 1
            data = json.dumps(frame, separators=(",", ":")).encode() + b"\n"
            server.stdin.write(data)
            server.stdin.flush()
            if notify:
                return
            raw = server.stdout.readline()
            assert b"offer.invalid" not in raw and b"private-marker" not in raw, raw[:200]
            if method == "tools/call":
                print(params["name"], "request bytes", len(data), "response bytes", len(raw))
            return json.loads(raw)["result"]

        rpc.counter = 1

        def run(**args):
            return rpc("tools/call", {"name": "run_job", "arguments": {**ARGS, **args}})["structuredContent"]

        rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}})
        rpc("notifications/initialized", {}, notify=True)
        assert rpc("tools/list", {})["tools"][0]["annotations"]["openWorldHint"]
        path.write_text("{}")
        assert "error" in run(url=origin + "/private-marker")
        requests([])
        assert check(run()["refresh"]) == expected
        assert check(run()["refresh"]) == expected
        Sellers.d = None
        failed = run()["refresh"]
        assert failed["results"][3]["status"] == "failed"
        requests(EXPECTED)
        Sellers.d = "d-corrected.html"
        sleep(2.1)
        retry = run(retry="D", previous=failed["summary"]["run"])["refresh"]
        assert retry["summary"]["requests"] == 2 and retry["summary"]["incomplete"]
        assert retry["summary"]["freshness"] == "expired"
        for previous, retained in zip(failed["results"][:3], retry["results"][:3]):
            assert retained["readAt"] == previous["readAt"] and retained["reused"]
            assert "STALE_INPUT" in retained["issues"] and retained["status"] == "needs_review"
        assert retry["results"][3]["status"] == "ok" and overall(retry) is None
        requests([RULES, "/D"])
        assert run()["error"]["code"] == "LIMIT_REACHED"
        requests([])
        assert server.communicate(timeout=6) == (b"", b"")
        assert server.returncode == 0

    grant["maxAgeSeconds"] = 60
    path.write_text(json.dumps(grant))
    fresh = json.loads(invoke(*approved).stdout)
    assert overall(fresh) == ["D"]
    fresh["results"][0]["evidenceTruncated"] = True
    assert overall(fresh) is None
    requests(EXPECTED)

    # A hostile page tries to navigate outside the grant when the selected option is clicked.
    Sellers.b = INITIAL.replace("fetch('/quote')", "location.href='http://elsewhere.invalid/private-marker'; return; fetch('/quote')")
    with subprocess.Popen([host, "mcp", "--job", job, *approved], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE) as server:
        rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}})
        rpc("notifications/initialized", {}, notify=True)
        failed = run()["refresh"]
        b = failed["results"][1]
        # The library rejects the cross-origin destination before the transport sees a URL.
        assert b["reason"] == "DOM" and b["recovery"] == "CHECK_SOURCE" and overall(failed) is None, b
        action = b["actionFailure"]
        assert action["step"] == 2 and action["code"] == "ACTION_UNCERTAIN" and action["lastObservation"]["step"] == 1
        requests([name for name in EXPECTED if name != "/quote"])
        current = failed["summary"]["run"]
        proof = rpc("tools/call", {"name": "explain_result", "arguments": {"run": current, "source": "B"}})
        assert proof["structuredContent"]["explanation"]["diagnostics"] == [action]
        assert run(retry="B", previous=current)["error"]["code"] == "DENIED"
        assert run()["error"]["code"] == "DENIED"
        requests([])
        assert server.communicate(timeout=6) == (b"", b"")

    Sellers.b = "blocked"
    with subprocess.Popen([*compact, *approved], stdout=subprocess.PIPE, stderr=subprocess.PIPE) as process:
        try:
            assert STARTED.wait(8)
            children = subprocess.check_output(["pgrep", "-P", str(process.pid)]).splitlines()
            process.send_signal(signal.SIGINT)
            assert process.communicate(timeout=6) == (b"", b"") and process.returncode == 130
            for pid in children:
                try:
                    os.kill(int(pid), 0)
                except ProcessLookupError:
                    continue
                raise AssertionError("orphaned worker")
        finally:
            RESUME.set()
    requests(EXPECTED[:5])


if __name__ == "__main__":
    signal.alarm(120)
    with TemporaryDirectory() as work, ThreadingHTTPServer(("127.0.0.1", 0), Sellers) as service:
        thread = Thread(target=service.serve_forever, daemon=True)
        thread.start()
        try:
            exercise(Path(sys.argv[1]).resolve(), Path(work) / "grant.json", f"http://offer.invalid:{service.server_port}")
        finally:
            service.shutdown()
            thread.join()
