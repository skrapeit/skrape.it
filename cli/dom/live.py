"""Send commands over real pipes to the packaged foreground session."""
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import time
from tempfile import TemporaryDirectory
from threading import Thread
from http.server import ThreadingHTTPServer

from online import BLOCKED, DONE, FIXTURES, PLAN, REQUESTS, RULES, STALE, Shop, invoke, stale_requests

RECIPE = ["--recipe", FIXTURES / "shop-b-recipe.json"]
PAGE = FIXTURES / "shop-b.html"
EXPECTED = {"sku": "BLACK-256-X1", "region": "DE", "cents": 48900}


def encode(frame):
    return json.dumps(frame, separators=(",", ":")).encode() + b"\n"


class Client:
    def __init__(self, host, *source, steps=PLAN, mode="--jsonl", seconds=20, command="session"):
        self.process = subprocess.Popen(
            [host, command, *source, *RECIPE, *steps, mode, "--seconds", str(seconds)],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
        )
        self.handle = {}
        self.sent = self.received = 0

    def send(self, command):
        line = encode(command)
        self.sent += len(line)
        self.process.stdin.write(line)
        self.process.stdin.flush()

    def reply(self):
        line = self.process.stdout.readline()
        assert line and len(line) < 34000 and b"private-marker" not in line and b"cart=42" not in line, line[:120]
        self.received += len(line)
        return json.loads(line)

    def exchange(self, op, **args):
        self.send({"op": op, **args})
        return self.reply()

    def call(self, op, **args):
        answer = self.exchange(op, **{**self.handle, **args})
        if "code" not in answer:
            self.handle = {"session": answer["session"], "ifRevision": answer["revision"]}
        return answer

    def finish(self, status=0):
        out, err = self.process.communicate(timeout=6)
        assert self.process.returncode == status and not out and not err, (self.process.returncode, out, err)


def compare(host, root, source):
    batch = invoke(host, "extract", "--engine", "dom", *source, *RECIPE, *PLAN)["results"][0]
    assert batch["rows"] == [EXPECTED]
    expected = [(RULES, None), ("/shop", None), ("/cart/quote", "cart=42")] if "--url" in source else []
    assert REQUESTS == expected
    REQUESTS.clear()
    client = Client(host, *source)
    assert client.call("open")["revision"] == 0
    status = client.call("status")
    assert set(status) == {"session", "revision", "untrusted", "engine", "network",
                           "remainingSeconds", "idleSeconds", "remainingSteps"}
    assert status["revision"] == 0 and status["engine"] == "dom"
    assert status["network"] == bool(expected) and status["remainingSteps"] == 5
    assert 0 < status["remainingSeconds"] <= 20 and status["idleSeconds"] == 300
    assert client.call("status", session="other")["code"] == "DENIED"
    assert client.call("status", step=1)["code"] == "INVALID_INPUT"
    before = client.call("extract")
    assert before["rows"][0]["cents"] == 39900 and not before["complete"]
    assert client.call("inspect")["actions"][0]["matched"] == 1
    assert client.call("act", step=1, selector="#other")["code"] == "INVALID_INPUT"
    assert client.call("act", step=5) == {
        "code": "ACTION_TARGET_COUNT", "retryable": False, "step": 5, "revision": 0, "matched": 0,
    }
    first = {"op": "act", **client.handle, "step": 1}
    # Two writers both observed revision zero. Exactly one mutation may commit.
    client.send(first)
    client.send(first)
    assert client.reply()["revision"] == 1
    assert client.reply()["code"] == "STALE_REVISION"
    client.handle["ifRevision"] = 1
    assert client.call("status", ifRevision=0)["code"] == "STALE_REVISION"
    assert client.call("status")["remainingSteps"] == 4
    changes = set()
    for step in (2, 3, 4, 5):
        answer = client.call("act", step=step)
        assert answer["revision"] == step, answer
        changes.update(answer["changed"])
    assert changes == set(EXPECTED)
    assert client.call("status")["remainingSteps"] == 0
    current = client.call("extract")
    assert client.call("extract") == current
    assert current["complete"] and current["rows"] == batch["rows"] and current["evidence"] == batch["evidence"]
    assert REQUESTS == expected
    record = client.call("export")["bundle"]
    assert record == {"plan": json.loads(PLAN[1].read_text()), "recipe": json.loads(RECIPE[1].read_text())}
    print("live", "online" if expected else "offline", "input", client.sent, "output", client.received)
    client.call("close")
    client.finish()
    REQUESTS.clear()
    if not expected:
        # Export carries rules only. The caller supplies public fixtures and parameters separately.
        path = root / "export.json"
        path.write_text(json.dumps(record["plan"]))
        assert_replay(host, path, RECIPE[1])


def assert_replay(host, plan, recipe):
    command = ["extract", "--engine", "dom", PAGE, "--plan", plan, "--recipe", recipe, "--param"]
    assert invoke(host, *command, "region=DE")["results"][0]["rows"] == [EXPECTED]
    assert invoke(host, *command, "region=XX", status=4)["results"][0]["status"] == "failed"


def file_export(host, root):
    destination = root / "private-marker"
    client = Client(host, PAGE, "--export-dir", destination)
    client.call("open")
    assert client.call("export")["code"] == "NO_STEPS"
    assert not destination.exists()
    for step in range(1, 6):
        assert client.call("act", step=step)["revision"] == step
    assert client.call("export", path="elsewhere")["code"] == "INVALID_INPUT"
    assert client.call("export", ifRevision=0)["code"] == "STALE_REVISION"
    assert not destination.exists()
    receipt = client.call("export")
    assert receipt["saved"] and receipt["revision"] == 5 and "bundle" not in receipt
    assert client.call("export")["code"] == "EXPORT_EXISTS"
    assert client.call("extract")["rows"] == [EXPECTED]
    client.call("close")
    client.finish()

    plan, recipe = destination / "plan.json", destination / "recipe.json"
    assert set(destination.iterdir()) == {plan, recipe}
    for path in (destination, plan, recipe):
        assert path.stat().st_mode & 0o077 == 0
    assert json.loads(plan.read_text()) == json.loads(PLAN[1].read_text())
    assert json.loads(recipe.read_text()) == json.loads(RECIPE[1].read_text())
    assert_replay(host, plan, recipe)
    exported_job(host, root, plan)

    alias = root / "alias"
    alias.symlink_to(destination, target_is_directory=True)
    for path, code in [(alias, "EXPORT_EXISTS"), (root / "missing" / "new", "EXPORT_FAILED")]:
        blocked = Client(host, PAGE, "--export-dir", path)
        blocked.call("open")
        assert blocked.call("act", step=1)["revision"] == 1
        assert blocked.call("export")["code"] == code
        blocked.finish()


def others(host, root, origin):
    # A full navigation replaces the document. Only the approved cookie crosses the boundary.
    plan = root / "move.json"
    plan.write_text(json.dumps({"planVersion": 1, "steps": [
        {"type": "click", "selector": "#next"}, {"type": "click", "selector": "#finish"}]}))
    online = ["--url", origin + "/move", "--allow-network"]
    steps = ["--plan", plan]
    assert invoke(host, "session", "--url", origin + "/move", *RECIPE, *steps, status=2) == "DENIED"
    assert not REQUESTS
    first = Client(host, *online, steps=steps)
    second = Client(host, PAGE)
    one = first.call("open")
    two = second.call("open")
    assert one["session"] != two["session"]
    assert second.call("act", step=1, session=one["session"])["code"] == "DENIED"
    assert first.call("act", step=1)["revision"] == 1
    assert first.call("act", step=1)["code"] == "DENIED"
    assert first.call("act", step=2)["changed"] == ["cents"]
    assert first.call("extract")["rows"] == [{"cents": 49900}]
    assert second.call("extract")["rows"][0]["sku"] == "C128"
    # Skipping Enter after its one-shot fill permanently removes that permission.
    assert second.call("act", step=1)["revision"] == 1
    assert second.call("act", step=3)["revision"] == 2
    assert second.call("act", step=2)["code"] == "DENIED"
    assert second.call("status")["remainingSteps"] == 2
    assert [action["step"] for action in second.call("inspect")["actions"]] == [4, 5]
    assert REQUESTS == [(RULES, None), ("/move", None), ("/cart/order", "cart=42")]
    REQUESTS.clear()
    first.finish()
    second.finish()

    denied = Client(host, "--url", origin + "/deny", "--allow-network", steps=steps)
    denied.call("open")
    assert denied.call("act", step=1)["code"] == "ACTION_UNCERTAIN"
    denied.finish(4)
    assert REQUESTS == [(RULES, None), ("/deny", None)]
    REQUESTS.clear()

    blocked = Client(host, "--url", origin + "/hidden", "--allow-network", steps=steps)
    assert blocked.call("open")["code"] == "ROBOTS"
    blocked.finish(4)
    assert REQUESTS == [(RULES, None)]
    REQUESTS.clear()

    for path in STALE:
        stale = Client(host, "--url", origin + path, "--allow-network")
        stale.call("open")
        assert stale.call("act", step=1)["revision"] == 1
        failure = stale.call("act", step=2)
        assert failure["code"] == "ACTION_UNCERTAIN" and failure["step"] == 2 and failure["revision"] == 1
        assert failure["lastObservation"]["step"] == 1 and len(failure["lastObservation"]["htmlSha256"]) == 64
        stale.finish(4)
        assert REQUESTS == stale_requests(path), REQUESTS
        REQUESTS.clear()

    # Start-up, discovery and a disconnect may not acquire the approved page.
    cancelled = Client(host, *online, steps=steps, mode="--mcp")
    cancelled.send({"jsonrpc": "2.0", "id": 0, "method": "ping"})
    assert cancelled.reply()["result"] == {}
    cancelled.finish()
    assert not REQUESTS

    # A click which initiated navigation may already have taken effect.
    slow = Client(host, "--url", origin + "/slow", "--allow-network", steps=steps, seconds=2)
    slow.call("open")
    slow.send({"op": "act", **slow.handle, "step": 1})
    try:
        assert BLOCKED.wait(6)
        assert slow.reply() == {"code": "ACTION_UNCERTAIN", "retryable": False, "step": 1, "revision": 0}
        slow.finish(4)
    finally:
        DONE.set()
    assert REQUESTS == [(RULES, None), ("/slow", None), ("/stall", None)]
    REQUESTS.clear()


def worker_pid(session):
    listing = subprocess.run(["pgrep", "-P", str(session.process.pid)], capture_output=True, check=True)
    return int(listing.stdout.splitlines()[0])


def assert_reaped(pid):
    try:
        os.kill(pid, 0)
    except ProcessLookupError:
        return
    raise AssertionError("live worker left after session shutdown")


def expect_expiry(client, code, partial=b""):
    client.call("open")
    pid = worker_pid(client)
    if partial:
        client.process.stdin.write(partial)
        client.process.stdin.flush()
    assert client.process.wait(timeout=6) == 4
    assert client.process.stderr.read().strip() == code
    assert_reaped(pid)


def blocked_output(host):
    # Simulate a client that never reads its reply. The writer must not
    # keep the worker alive until the much later absolute deadline.
    read, write = os.pipe()
    try:
        os.set_blocking(write, False)
        try:
            while True:
                os.write(write, b"x" * 512)
        except BlockingIOError:
            pass
        os.set_blocking(write, True)
        with subprocess.Popen([host, "session", PAGE, *RECIPE, *PLAN, "--jsonl",
                               "--idle-seconds", "2", "--seconds", "20"],
                              stdin=subprocess.PIPE, stdout=write, stderr=subprocess.PIPE) as process:
            try:
                process.stdin.write(encode({"op": "open"}))
                process.stdin.flush()
                assert process.wait(timeout=8) == 4
            finally:
                if process.poll() is None:
                    process.terminate()
    finally:
        os.close(write)
        os.close(read)


def deadlines(host, origin):
    for option, invalid in [("--seconds", "1801"), ("--idle-seconds", "0"), ("--idle-seconds", "301")]:
        assert invoke(host, "session", PAGE, *RECIPE, *PLAN, option, invalid, status=2) == "INVALID_LIMIT"

    expect_expiry(Client(host, PAGE, "--idle-seconds", "2"), b"SESSION_IDLE_TIMEOUT", b'{"op":')
    expect_expiry(Client(host, PAGE, seconds=2), b"SESSION_EXPIRED")
    blocked_output(host)

    # Cover the original host AND native online page lifetime. A cached read
    # would not detect a page whose next snapshot was still capped at 20s.
    online = Client(host, "--url", origin + "/shop", "--allow-network", seconds=60)
    online.call("open")
    time.sleep(21)
    for step in range(1, 6):
        assert online.call("act", step=step)["revision"] == step
    assert online.call("extract")["rows"] == [EXPECTED]
    online.call("close")
    online.finish()
    assert REQUESTS == [(RULES, None), ("/shop", None), ("/cart/quote", "cart=42")]
    REQUESTS.clear()


def limits(host, root):
    bad = Client(host, PAGE)
    bad.call("open")
    pid = worker_pid(bad)
    bad.process.stdin.write(b"!" * 131073 + encode({"op": "act", **bad.handle, "step": 1}))
    bad.process.stdin.flush()
    assert bad.reply()["code"] == "INVALID_INPUT"
    assert bad.call("inspect")["revision"] == 0
    bad.finish()
    assert_reaped(pid)

    interrupted = Client(host, PAGE)
    interrupted.call("open")
    pid = worker_pid(interrupted)
    interrupted.process.send_signal(signal.SIGINT)
    interrupted.finish(130)
    assert_reaped(pid)

    vanished = Client(host, PAGE)
    vanished.call("open")
    pid = worker_pid(vanished)
    vanished.process.stdout.close()
    vanished.send({"op": "act", **vanished.handle, "step": 1})
    assert vanished.process.wait(timeout=6) == 4
    assert_reaped(pid)

    large = root / "large.html"
    large.write_text('<main id="offer" data-sku="' + 'a' * 4097 + '"></main>')
    incomplete = Client(host, large)
    incomplete.call("open")
    assert not incomplete.call("extract")["complete"]
    incomplete.finish()

    decimal = root / "decimal.json"
    decimal.write_text(RECIPE[1].read_text().replace('"expectRows": 1', '"expectRows": 1e0'))
    prompt = subprocess.run([host, "session", PAGE, "--recipe", decimal, *PLAN],
                            input=b"status\ninspect\nact 1\nact 1\nexport\nclose\n", capture_output=True, timeout=8, check=True)
    assert b"skrape [rev 1, 4 steps left" in prompt.stderr and b"Use inspect" in prompt.stderr
    replies = [json.loads(line) for line in prompt.stdout.splitlines()]
    assert replies[1]["remainingSteps"] == 5 and replies[4]["code"] == "DENIED"
    export = replies[-2]["bundle"]
    assert export["plan"]["steps"] == [json.loads(PLAN[1].read_text())["steps"][0]]
    assert b'"DE"' not in encode(export) and b'"session"' not in encode(export)


def shell_prompt(host):
    pages = ["--page", f"A={PAGE}", "--page", f"B={PAGE}"]
    command = [host, "shell", *pages, *RECIPE, *PLAN]
    prompt = subprocess.run(command, input=(
        b"open A\nopen B\nuse A\nact 1\nact 2\nact 3\nact 4\nact 5\nextract\n"
        b"@B extract\nsessions\nclose A\nsessions\nstatus\nuse B\nstatus\nquit\n"
    ), capture_output=True, timeout=15, check=True)
    data = [json.loads(line) for line in prompt.stdout.splitlines()]
    assert data[8]["rows"] == [EXPECTED] and data[9]["rows"][0]["cents"] == 39900
    assert data[10]["selected"] == "A" and data[10]["sessions"]["B"]["revision"] == 0
    assert "selected" not in data[12] and list(data[12]["sessions"]) == ["B"]
    assert data[13]["code"] == "DENIED" and data[15]["remainingSteps"] == 5
    assert b"skrape [A]" in prompt.stderr and b"skrape [B]" in prompt.stderr


def two_online_shops(host, origin):
    client = Client(host, "--url", f"A={origin}/shop", "--url", f"B={origin}/shop-b",
                    "--allow-network", command="shell")
    handles = []
    for name in "AB":
        client.send({"op": "open", "name": name})
        handles.append({"session": client.reply()["session"], "ifRevision": 0})
    for handle in handles:
        action = {"op": "act", "step": 1, **handle}
        client.send(action)
        client.send(action)
        assert client.reply()["revision"] == 1
        assert client.reply()["code"] == "STALE_REVISION"
        for step in range(2, 6):
            handle["ifRevision"] = step - 1
            client.send({"op": "act", "step": step, **handle})
            assert client.reply()["revision"] == step
    assert REQUESTS == [(RULES, None), ("/shop", None), (RULES, None), ("/shop-b", None),
                        ("/cart/quote", "cart=42"), ("/cart/quote", "cart=73")]
    REQUESTS.clear()
    client.finish()


def shell_deadline(host, root, origin):
    plan = root / "slow.json"
    plan.write_text(json.dumps({"planVersion": 1, "steps": [{"type": "click", "selector": "#next"}]}))
    BLOCKED.clear()
    DONE.clear()
    client = Client(host, "--url", f"slow={origin}/slow", "--allow-network", steps=["--plan", plan],
                    command="shell", seconds=4)
    client.send({"op": "sessions"})
    assert client.reply()["available"] == ["slow"]
    time.sleep(1.1)
    client.send({"op": "open", "name": "slow"})
    handle = {"session": client.reply()["session"], "ifRevision": 0}
    client.send({"op": "status", **handle})
    assert client.reply()["remainingSeconds"] <= 2
    client.send({"op": "act", "step": 1, **handle})
    try:
        assert BLOCKED.wait(6)
        assert client.reply()["code"] == "ACTION_UNCERTAIN"
        client.finish(4)
    finally:
        DONE.set()
    assert REQUESTS == [(RULES, None), ("/slow", None), ("/stall", None)]
    REQUESTS.clear()


def shell(host, root, origin):
    shell_prompt(host)
    names = ["--page", f"local={PAGE}", "--url", f"shop={origin}/shop", "--allow-network"]
    for bindings, code in [
        (["--page", f"A={PAGE}"] * 5, "INVALID_LIMIT"),
        (["--page", f"A={PAGE}"] * 2, "INVALID_INPUT"),
        (["--url", f"A={origin}/shop"], "DENIED"),
    ]:
        assert invoke(host, "shell", *bindings, *RECIPE, *PLAN, status=2) == code

    client = Client(host, *names, command="shell")
    call = client.exchange

    assert call("sessions") == {"available": ["local", "shop"], "sessions": {}}
    assert call("open", name="private-marker")["code"] == "DENIED"
    assert call("open", name="shop", url="private-marker")["code"] == "INVALID_INPUT"
    assert not REQUESTS
    a = {"session": call("open", name="local")["session"], "ifRevision": 0}
    assert call("open", name="local")["code"] == "ALREADY_OPEN"
    b = {"session": call("open", name="shop")["session"], "ifRevision": 0}
    assert call("use", name="shop")["code"] == "DENIED"
    assert call("status", **b)["network"] and not call("status", **a)["network"]
    targets = call("inspect", **a)["actions"]
    fill = targets[0]["ref"]
    assert "ref" not in targets[1] and "ref" not in targets[4]
    assert call("inspect", **b, ref=fill)["code"] == "DENIED"
    assert call("act", **a, ref=fill, step=1)["code"] == "INVALID_INPUT"
    assert call("inspect", **a, ref=fill)["actions"] == targets[:1]
    # References can never invoke live page handlers, even when the target is unique.
    assert call("act", **a, ref=targets[2]["ref"])["code"] == "INVALID_INPUT"
    assert call("act", **a, step=1)["revision"] == 1
    assert call("inspect", **a, ref=fill)["code"] == "STALE_REVISION"
    a["ifRevision"] = 1
    assert call("inspect", **a, ref=targets[2]["ref"])["code"] == "DENIED"
    assert call("changes", **a)["changed"] == []
    assert call("close", **a)["closed"]
    reopened = call("open", name="local")
    assert reopened["session"] != a["session"]
    assert call("extract", **a)["code"] == "DENIED"
    for step in range(1, 6):
        result = call("act", **b, step=step)
        b["ifRevision"] = step
        assert call("changes", **b) == result
    assert call("extract", **b)["rows"] == [EXPECTED]
    assert call("close", **b)["closed"]
    assert REQUESTS == [(RULES, None), ("/shop", None), ("/cart/quote", "cart=42")]
    REQUESTS.clear()
    local = worker_pid(client)
    client.finish()
    assert_reaped(local)

    # A hostile document cannot turn one reviewed ID into two valid references.
    duplicate = root / "duplicate.html"
    duplicate.write_text(PAGE.read_text() + '<input id="region">')
    invalid = Client(host, duplicate)
    invalid.call("open")
    target = invalid.call("inspect")["actions"][0]
    assert target["matched"] == 2 and "ref" not in target
    assert invalid.call("act", step=1)["code"] == "ACTION_TARGET_COUNT"
    invalid.finish()

    # Each idle deadline advances separately, even while the owner waits for stdin.
    client = Client(host, "--page", f"A={PAGE}", "--page", f"B={PAGE}",
                    "--idle-seconds", "3", command="shell")
    call = client.exchange
    call("open", name="A")
    pid = worker_pid(client)
    b = call("open", name="B")
    for _ in range(4):
        time.sleep(1)
        assert call("status", session=b["session"], ifRevision=0)["revision"] == 0
    assert list(call("sessions")["sessions"]) == ["B"]
    assert_reaped(pid)
    pid = worker_pid(client)
    client.process.send_signal(signal.SIGINT)
    client.finish(130)
    assert_reaped(pid)


def exported_job(host, root, plan):
    # The host brings a reviewed source. The export contains no page or parameter binding.
    job = plan.parent / "job.json"
    job.write_text(json.dumps({"jobVersion": 1, "id": "phone", "sources": [
        {"id": "shop", "file": "page.html", "recipe": "recipe.json"},
    ]}))
    page = plan.parent / "page.html"
    page.write_text(PAGE.read_text())
    baseline = root / "baseline"
    args = [job, "--plan", plan, "--param", "region=DE"]
    first = invoke(host, "run", *args, "--save", baseline, "--save-inputs")
    assert first["results"][0]["rows"] == [EXPECTED]
    assert invoke(host, "replay", baseline, "--offline")["results"][0]["rows"] == [EXPECTED]
    compare = ["--against", baseline, "--key", "sku"]
    assert invoke(host, "test", *args, *compare)["changes"] == 0
    assert invoke(host, "test", job, *compare, status=2) == "DENIED"
    foreign = root / "foreign"
    invoke(host, "extract", page, "--source", "shop", "--engine", "dom", "--base-url", "https://shop.example/start",
           "--plan", plan, "--param", "region=DE", *RECIPE, "--save", foreign, "--save-inputs")
    assert invoke(host, "test", *args, "--against", foreign, "--key", "sku", status=2) == "DENIED"
    compact = ["run", *args, "--compact", "--require-field"]
    ok = invoke(host, *compact, "shop/region=DE")
    assert ok["summary"]["freshness"] == "unknown" and ok["summary"]["requirements"] == "met"
    assert ok["results"][0]["evidence"] and ok["summary"]["requests"] == 0
    mcp_job(host, args, success=True)
    mcp_job(host, [*args[:-1], "region=XX"], success=False)
    assert invoke(host, *compact, "shop/region=XX", status=3)["summary"]["requirements"] == "unmet"
    assert invoke(host, "run", *args, "--allow-network", status=2) == "DENIED"
    page.write_text(PAGE.read_text().replace("48900", "49900"))
    assert invoke(host, "test", *args, *compare, status=3)["changes"] == 1
    page.write_text(PAGE.read_text().replace('id="black"', 'id="other"'))
    assert invoke(host, "test", *args, *compare, status=3)["unresolved"] == 1


def mcp_job(host, args, success):
    with subprocess.Popen([host, "mcp", "--job", *args], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE) as process:
        def request(method, params, notify=False):
            frame = {"jsonrpc": "2.0", "method": method, "params": params}
            if not notify:
                frame["id"] = 1
            process.stdin.write(encode(frame))
            process.stdin.flush()
            if not notify:
                return json.loads(process.stdout.readline())["result"]

        def call(name, payload):
            return request("tools/call", {"name": name, "arguments": payload})["structuredContent"]

        request("initialize", {"clientInfo": {"name": "fixture", "version": "1"}, "capabilities": {},
                               "protocolVersion": "2025-11-25"})
        request("notifications/initialized", {}, notify=True)
        tool = request("tools/list", {})["tools"][0]
        assert tool["name"] == "run_job" and not tool["annotations"]["openWorldHint"]
        schema = tool["outputSchema"]["oneOf"][0]["properties"]["refresh"]["properties"]["results"]["items"]
        assert "actionFailure" in schema["properties"] and "reason" not in schema["properties"]
        grant = {"job": "phone", "jobVersion": 1, "require": {"source": "shop", "field": "region", "value": "DE"}}
        assert call("run_job", dict(grant, plan="other"))["error"]["code"] == "INVALID_INPUT"
        for _ in range(8 if success else 1):
            response = call("run_job", grant)
            if os.environ.get("SKRAPE_VALIDATE_MCP") == "1":
                from jsonschema import validate
                validate(response, tool["outputSchema"])
            refresh = response["refresh"]
            record = refresh["results"][0]
            assert set(schema["required"]) <= record.keys() <= schema["properties"].keys()
            if success:
                assert record["rows"] == [EXPECTED] and refresh["summary"]["requirements"] == "met"
            else:
                failure = record["actionFailure"]
                assert failure["step"] == 4 and failure["lastObservation"]["step"] == 3
                explanation = call("explain_result", {"source": "shop", "run": refresh["summary"]["run"]})
                assert explanation["explanation"]["diagnostics"][0] == failure
        assert call("run_job", grant)["error"]["code"] == ("LIMIT_REACHED" if success else "DENIED")
        out, err = process.communicate(timeout=6)
        assert not out and not err and process.returncode == 0


def mcp(host, named=False):
    client = (Client(host, "--page", f"A={PAGE}", "--page", f"B={PAGE}", mode="--mcp", command="shell")
              if named else Client(host, PAGE, mode="--mcp"))

    def rpc(method, args, request=1):
        client.send({"jsonrpc": "2.0", "id": request, "method": method, "params": args})
        message = client.reply()
        assert message["id"] == request
        return message["result"]

    assert rpc("initialize", {"protocolVersion": "2025-11-25", "capabilities": {},
                              "clientInfo": {"name": "fixture", "version": "1"}})
    client.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
    tools = rpc("tools/list", {}, 2)["tools"]
    assert len(tools) == 1 and not tools[0]["annotations"]["readOnlyHint"]
    assert tools[0]["name"] == "browser_session"

    def call(request, op, **args):
        data = {"name": "browser_session", "arguments": {"op": op, **args}}
        return rpc("tools/call", data, request)["structuredContent"]

    if named:
        assert call(10, "sessions")["observation"]["available"] == ["A", "B"]
        assert call(11, "use", name="A")["error"]["code"] == "DENIED"
        assert call(12, "open", name="B")["observation"]["revision"] == 0
        assert call(13, "extract")["error"]["code"] == "DENIED"
    opened = call(3, "open", **({"name": "A"} if named else {}))["observation"]
    handle = {"session": opened["session"], "ifRevision": 0}
    assert call(4, "act", step=1.5, **handle)["error"]["code"] == "INVALID_INPUT"
    assert call(5, "act", step=1.0, session=opened["session"], ifRevision=0.0)["observation"]["revision"] == 1
    assert call(6, "act", step=1, **handle)["error"]["code"] == "STALE_REVISION"
    handle["ifRevision"] = 1
    assert "status" in tools[0]["inputSchema"]["properties"]["op"]["enum"]
    status = call(7, "status", **handle)["observation"]
    assert status["revision"] == 1 and status["remainingSteps"] == 4
    assert call(8, "close", **handle)["observation"]["closed"]
    client.finish()


def exercise(host, root, origin):
    others(host, root, origin)
    deadlines(host, origin)
    limits(host, root)
    file_export(host, root)
    mcp(host)
    mcp(host, named=True)
    shell(host, root, origin)
    two_online_shops(host, origin)
    shell_deadline(host, root, origin)
    compare(host, root, [PAGE])
    compare(host, root, ["--url", origin + "/shop", "--allow-network"])


if __name__ == "__main__":
    signal.alarm(165)
    os.environ.update(NO_PROXY="*", no_proxy="*")
    with TemporaryDirectory() as work, ThreadingHTTPServer(("127.0.0.1", 0), Shop) as service:
        thread = Thread(target=service.serve_forever, daemon=True)
        thread.start()
        try:
            exercise(Path(sys.argv[1]).resolve(), Path(work), f"http://offer.invalid:{service.server_port}")
        finally:
            service.shutdown()
            thread.join()
