"""Verify the exact test archives before unpacking. The ephemeral key is only a CI control."""
import hashlib
import json
import resource
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time

PAGE = b"""<main><span id="quote">stale</span></main>
<script>document.getElementById("quote").textContent = '19.95'</script>"""
ARGS = ["extract", "--css", "#quote"]
DOM = [*ARGS, "--engine", "dom"]
ENV = {"LANG": "C", "PATH": "/no-programs"}


def invoke(host, *args, data=b"", status=0, prefix=()):
    result = subprocess.run([*prefix, host, *args], input=data, capture_output=True, timeout=15, env=ENV)
    assert result.returncode == status, (args, result.returncode, result.stderr[:300])
    assert b"private-marker" not in result.stderr
    if status == 2:
        assert not result.stdout
        return json.loads(result.stderr)["code"]
    if status == 0:
        assert not result.stderr, result.stderr[:300]
    return json.loads(result.stdout)


def verify(archive, directory):
    digest = archive.with_suffix("").with_suffix(".sha256").read_text().split()[0]
    assert hashlib.sha256(archive.read_bytes()).hexdigest() == digest
    verify = ["openssl", "dgst", "-sha256", "-verify", "rehearsal.pub", "-signature", str(archive) + ".sig"]
    subprocess.run([*verify, archive], check=True)
    assert subprocess.run(verify, input=b"modified", capture_output=True).returncode != 0
    subprocess.run(["tar", "-xzf", archive.resolve(), "-C", directory], check=True)
    assert (directory / "notices" / "QUICKJS-LICENSE").is_file()
    assert (directory / "kotlin-native-licenses" / "LICENSE.txt").is_file()
    assert (directory / "THIRD-PARTY-NOTICES.txt").is_file()
    notices = (directory / "CLI-NOTICES.txt").read_text().splitlines()
    assert "kotlinx.coroutines by JetBrains" in notices and "Ktor HTTP by JetBrains" in notices
    assert (directory / "native.sb").is_file() and (directory / "lockdown.c").is_file()


def no_worker(host, reason):
    info = invoke(host, "capabilities")
    assert not info["browser"] and info["dom"]["reason"] == reason, info["dom"]
    assert invoke(host, *DOM, data=PAGE, status=2) == "CAPABILITY_UNAVAILABLE"
    assert invoke(host, *ARGS, data=PAGE)["results"][0]["rows"] == [{"value": "stale"}]


def isolation_required(host):
    if sys.platform == "darwin":
        profile = '(version 1)(allow default)(deny process-exec (literal "/usr/bin/sandbox-exec"))'
        prefix = ("/usr/bin/sandbox-exec", "-p", profile)
    else:
        prefix = ("/bin/sh", "-ec", 'ulimit -t 4; exec "$@"', "limit")
    info = invoke(host, "capabilities", prefix=prefix)
    assert not info["browser"] and info["dom"]["reason"] == "ISOLATION_UNAVAILABLE", info
    assert invoke(host, *DOM, status=2, data=PAGE, prefix=prefix) == "CAPABILITY_UNAVAILABLE"
    assert invoke(host, *ARGS, data=PAGE, prefix=prefix)["results"][0]["rows"] == [{"value": "stale"}]


def clean_linux(directory):
    command = ["docker", "run", "--rm", "-i", "--network=none", "--read-only", "--cap-drop=ALL",
               "--security-opt=no-new-privileges", "--user=65534:65534",
               "--tmpfs", "/tmp:rw,exec,nosuid,nodev,size=32m", "-v", f"{directory}:/app:ro",
               "ubuntu:24.04", "env", "-i", "PATH=/none", "/app/renamed host", *DOM]
    directory.chmod(0o755)
    result = subprocess.run(command, input=PAGE, capture_output=True, timeout=90, check=True)
    assert json.loads(result.stdout)["results"][0]["rows"] == [{"value": "19.95"}]


def cancelled(host):
    data = b"<script>while(true){}</script>"
    saved = host.parent / "cancelled"
    with subprocess.Popen([host, *DOM, "--save", saved], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, env=ENV) as process:
        process.stdin.write(data)
        process.stdin.close()
        # The CLI reserves this path only after the probe has been closed and reaped.
        until = time.monotonic() + 8
        while time.monotonic() < until:
            if saved.is_dir():
                child = subprocess.run(["pgrep", "-P", str(process.pid)], capture_output=True)
                if child.stdout:
                    pid = int(child.stdout.splitlines()[0])
                    break
            time.sleep(0.005)
        else:
            raise AssertionError("no render worker")
        process.send_signal(signal.SIGINT)
        assert process.wait(timeout=4) == 130
        assert not process.stdout.read()
        assert subprocess.run(["ps", "-p", str(pid)], capture_output=True).returncode != 0
    assert not saved.exists()
    invoke(host, *ARGS, "--save", saved, data=PAGE)


def measure(host):
    # This subprocess starts just the CLI. Keep tar, openssl and previous samples out of its RSS.
    start = time.monotonic()
    report = invoke(host, *DOM, data=PAGE)
    elapsed = time.monotonic() - start
    assert report["results"][0]["rows"] == [{"value": "19.95"}]
    unit = 1024 if sys.platform == "darwin" else 1
    print(json.dumps([elapsed, resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss // unit]))


def check_plan(host, directory):
    args = ["extract", "--engine", "dom", "--css", "#offer", "--type", "uint", "--attr", "data-eur-cents"]
    html = Path("shop-b.html").read_bytes()
    steps = ["--step", "fill:#region=region", "--step", "enter", "--step", "click:#black",
             "--step", "wait:#offer[data-ready=yes]", "--step", "assert:#offer[data-sku=BLACK-256-X1][data-region=DE]"]
    assert invoke(host, *args, data=html)["results"][0]["rows"] == [{"value": 39900}]
    baseline = directory / "action"
    saved = invoke(host, *args, "--param", "region=DE", "--plan", "shop-b.json",
                   "--save", baseline, "--save-inputs", data=html)
    alternative = invoke(host, *args, *steps, "--param", "region=DE", data=html)
    expected = saved["results"][0]
    assert expected["rows"] == [{"value": 48900}]
    assert alternative["results"][0] == dict(expected, run=alternative["summary"]["run"])
    receipt = json.loads((baseline / "checkpoints-0.json").read_bytes())
    assert [item["type"] for item in receipt["observations"]] == ["fill", "enter", "click", "wait", "assert"]
    assert receipt["observations"][-1]["htmlSha256"] == hashlib.sha256((baseline / "page-0.html").read_bytes()).hexdigest()
    assert invoke(host, *args, "--plan", "shop-b.json", status=2) == "MISSING_PARAMETER"
    assert invoke(host, *args, "--step", "javascript:secret", status=2) == "UNSUPPORTED_OPERATION"
    assert invoke(host, *args, "--step", "enter", status=2) == "INVALID_INPUT"
    assert invoke(host, *args, "--step", "click:#black", "--plan", "shop-b.json", status=2) == "INVALID_INPUT"
    assert invoke(host, *args, *(["--step", "click:#black"] * 33), status=2) == "INVALID_LIMIT"
    assert invoke(host, "extract", "--css", "#offer", *steps, status=2) == "CAPABILITY_UNAVAILABLE"
    assert invoke(host, *args, "--step", "enter", "--step", "unknown", status=2) == "INVALID_INPUT"
    assert invoke(host, *args, "--step", "unknown", "--step", "enter:x", status=2) == "UNSUPPORTED_OPERATION"
    protected = directory / "action-protected"
    sensitive = html + b'<script>history.replaceState({}, "", "/?private-marker")</script>'
    invoke(host, *args, "--base-url", "https://shop.example/phone", *steps, "--param", "region=DE",
           "--save", protected, "--save-inputs", data=sensitive, status=4)
    source = json.loads((protected / "manifest.json").read_bytes())["sources"][0]
    assert source["rendererVersion"] and source["planSha256"] and source["checkpointsSha256"]
    assert not (protected / "page-0.html").exists()
    assert all(b"private-marker" not in p.read_bytes() for p in protected.iterdir())
    for action in ("wait", "assert"):
        page = html + b'<article data-ready="yes"></article>'
        invoke(host, *args, "--step", action + ":article[data-ready=yes]", data=page)
    invalid = directory / "plan.json"
    for change in ({"planVersion": "1"}, {"steps": [{}]}, {"steps": [{"type": True}]}):
        invalid.write_text(json.dumps({"planVersion": 1, "steps": [{"type": "click", "selector": "#black"}], **change}))
        assert invoke(host, *args, "--plan", invalid, status=2) == "INVALID_INPUT"
    invalid.write_text('{"planVersion":1e0,"steps":[{"type":"assert","selector":"#offer"}]}')
    invoke(host, *args, "--plan", invalid, data=html)
    partial = directory / "partial"
    failure = invoke(host, *args, *steps[:-1], steps[-1].replace("BLACK", "black"), "--param", "region=DE",
                     "--save", partial, "--save-inputs", data=html, status=4)["results"][0]
    assert not failure["rows"]
    problem = failure["diagnostics"][0]
    assert problem["step"] == 5 and problem["matched"] == 0
    latest = json.loads((partial / "checkpoints-0.json").read_bytes())["observations"]
    assert len(latest) == 4 and latest[-1] == problem["lastObservation"]
    assert not (partial / "page-0.html").exists()
    assert invoke(host, "replay", partial, status=2) == "INPUT_MISSING"
    for markup, actions, code, number, matched in [
        (html + b'<button id="black">second</button>', steps, "ACTION_TARGET_COUNT", 3, 2),
        (html, ["--step", "assert:#offer[data-region=DE]"], "ACTION_TARGET_COUNT", 1, 0),
        (html, ["--step", "wait:#absent"], "WAIT_TIMEOUT", 1, None),
        (b'<a id="link" href="https://elsewhere.invalid/">go</a>', ["--step", "click:#link"],
         "ACTION_UNCERTAIN", 1, None),
    ]:
        params = ["--param", "region=DE"] if actions == steps else []
        result = invoke(host, *args, *actions, *params, data=markup, status=4)["results"][0]
        assert result["rows"] == []
        issue = result["diagnostics"][0]
        assert (issue["code"], issue["step"], issue.get("matched")) == (code, number, matched), issue
        assert not issue["retryable"]
    return baseline, saved


def check_single(binary, directory):
    import live

    for name in ("README.md", "SKILL.md", "shop-b.html", "shop-b.json", "shop-b-recipe.json"):
        assert (directory / name).is_file()
    example = subprocess.run(
        [sys.executable, directory / "two_sessions.py", binary], capture_output=True, check=True,
        text=True, env=ENV, timeout=30,
    )
    assert example.stdout.splitlines() == [
        "A after selection 48900", "B before selection 39900", "B after A closed 48900",
    ]
    assert not example.stderr

    manifest = json.loads(Path("manifest.json").read_bytes())
    sbom = (directory / "sbom.cdx.json").read_bytes()
    assert manifest["sbomSha256"] == hashlib.sha256(sbom).hexdigest()
    assert manifest["executableSha256"] == hashlib.sha256(binary.read_bytes()).hexdigest()
    assert manifest["engines"] == ["html", "http", "dom"]
    assert json.loads(sbom)["metadata"]["component"]["version"] == manifest["version"]
    demo = directory / "shops/job.json"
    baseline = directory / "verified shops"
    offers = invoke(binary, "run", demo, "--save", baseline, "--save-inputs")
    assert [r["source"] for r in offers["results"]] == ["A", "B", "C", "D"]
    assert offers["results"][3]["rows"][0]["prices"] == ["469.00", "519.00"]
    assert invoke(binary, "replay", baseline, "--offline") == offers
    assert invoke(binary, "explain", baseline, "--source", "D")
    invoke(binary, "extract", "-", "--css", "h1", "--one", data=b"<p>none</p>", status=3)
    path = directory / "Käse & Café.html"
    path.write_bytes("<h1>Café</h1>\r\n".encode())
    assert invoke(binary, "extract", path, "--css", "h1")["results"][0]["rows"] == [{"value": "Café"}]

    # Move just the executable to a clean directory. No sidecar or first-run installer.
    with tempfile.TemporaryDirectory(prefix="one file ") as temp:
        standalone = Path(temp).resolve() / "shop tool"
        standalone.write_bytes(binary.read_bytes())
        standalone.chmod(0o555)
        info = invoke(standalone, "capabilities", "--json")
        assert info["cliVersion"] == manifest["version"]
        assert info["parserVersion"] == manifest["parserSha256"]
        assert info["dom"]["workerSha256"] == manifest["workerSha256"]
        for feature in ("html", "http", "dom", "session"):
            assert invoke(standalone, "capabilities", "--require", feature) == info
        assert info["dom"]["network"] and info["dom"]["session"] and info["dom"]["plans"]
        assert info["mcp"]["network"] and "session" in info["commands"]
        for args in (ARGS, DOM):
            url = [*args, "--url", "http://offer.invalid:8080/shop"]
            assert invoke(standalone, *url, status=2) == "DENIED"
            assert invoke(standalone, *url, "--allow-network", status=2) == "DENIED"
        live.compare(standalone, directory, [live.PAGE])
        live.mcp(standalone)
        live.mcp(standalone, named=True)
        live.shell_prompt(standalone)
        qualification = [sys.executable, "-B", "qualify.py", standalone, "--cycles", str(cycles)]
        if "--qualify" in sys.argv:
            qualification.extend(["--expected-host", manifest["qualificationHost"]])
        subprocess.run(qualification, timeout=90 + cycles, check=True)
        assert list(standalone.parent.iterdir()) == [standalone]

    result = subprocess.run(
        [binary, "session", "shop-b.html", "--recipe", "shop-b-recipe.json",
         "--plan", "shop-b.json", "--param", "region=DE"],
        input=b"act 1\nact 2\nact 3\nact 4\nact 5\nextract\nclose\n",
        cwd=directory, env=ENV, capture_output=True, timeout=25, check=True,
    )
    replies = [json.loads(line) for line in result.stdout.splitlines()]
    assert replies[-2]["rows"] == [live.EXPECTED] and replies[-1]["closed"]


def check(directory, kind):
    binary = directory / "renamed host"
    (directory / "skrape").rename(binary)
    link = directory / "shortcut"
    link.symlink_to(binary)
    worker = directory / "skrape-worker"
    single = kind == "single"
    layout = "embedded" if single else kind
    assert worker.exists() == (layout == "companion")
    metrics = subprocess.check_output([sys.executable, __file__, "--measure", link], timeout=20)
    elapsed, rss = json.loads(metrics)
    print(kind, "peak RSS KiB", rss)
    info = invoke(link, "capabilities")
    assert info["browser"] and info["network"] == single and info["dom"]["layout"] == layout
    assert info["dom"]["reason"] == "READY"
    if single:
        check_single(binary, directory)
    assert invoke(link, *ARGS, data=PAGE)["results"][0]["rows"] == [{"value": "stale"}]
    assert invoke(link, "--session", status=2) in ("INVALID_INPUT", "CAPABILITY_UNAVAILABLE")
    assert invoke(link, *DOM, "--allow-network", status=2) == ("INVALID_INPUT" if single else "DENIED")
    assert invoke(link, *DOM, data=b"<script>throw Error('private-marker')</script>", status=4)["summary"]["failed"] == 1
    assert invoke(link, *DOM, data=b"<script>location.href='/away'</script>", status=4)["summary"]["failed"] == 1
    assert invoke(link, *DOM, data=b"<script>while(true){}</script>", status=4)["summary"]["failed"] == 1
    if not info["network"]:
        for command in (DOM, ["session"]):
            error = subprocess.run(
                [link, *command, "--url", "https://private-marker.example/", "--allow-network"],
                input=b"", env=ENV, capture_output=True, timeout=10,
            )
            assert error.returncode == 2 and not error.stdout and b"private-marker" not in error.stderr
            diagnostic = json.loads(error.stderr)
            assert diagnostic["code"] == "DENIED" and "build with HTTP" in diagnostic["hint"]
    saved = directory / "saved"
    original = invoke(link, *DOM, "--save", saved, "--save-inputs", data=PAGE)
    metadata = json.loads((saved / "manifest.json").read_bytes())["sources"][0]
    assert metadata["rendererVersion"] == info["dom"]["workerSha256"]
    assert metadata["inputSha256"] == hashlib.sha256((saved / "page-0.html").read_bytes()).hexdigest()
    isolation_required(link)
    history = b"""<a href="offer">Link</a><script>history.replaceState({}, "", "/updated/")</script>"""
    folder = directory / "history"
    changed = invoke(link, "extract", "--engine", "dom", "--base-url", "https://shop.example/old/",
                     "--css", "a", "--attr", "href", "--type", "url", "--save", folder, "--save-inputs", data=history)
    assert changed["results"][0]["rows"] == [{"value": "https://shop.example/updated/offer"}]
    assert json.loads((folder / "manifest.json").read_bytes())["sources"][0]["baseUrl"] == "https://shop.example/updated/"
    assert invoke(link, "replay", folder) == changed
    query = history.replace(b"/updated/", b"/updated/?private-marker#detail")
    args = ["extract", "--engine", "dom", "--base-url", "https://shop.example/old/",
            "--css", "a", "--attr", "href", "--type", "url"]
    resolved = invoke(link, *args, data=query)
    assert resolved["results"][0]["rows"] == [{"value": "https://shop.example/updated/offer"}]
    protected = directory / "protected"
    invoke(link, *args, "--save", protected, data=query, status=4)
    assert all(b"private-marker" not in p.read_bytes() for p in protected.iterdir())
    cancelled(link)
    baseline, action = check_plan(link, directory)
    if sys.platform == "linux":
        clean_linux(directory)
    if worker.exists():
        original_bytes = worker.read_bytes()
        worker.unlink()
        no_worker(link, "WORKER_MISSING")
        worker.symlink_to(binary)
        no_worker(link, "WORKER_MISSING")
        worker.unlink()
        worker.write_bytes(original_bytes[:-1] + bytes([original_bytes[-1] ^ 1]))
        no_worker(link, "WORKER_MISMATCH")
    assert invoke(link, "replay", saved) == original
    assert invoke(link, "replay", baseline, "--offline") == action
    for name in ("plan-0.json", "checkpoints-0.json"):
        path = baseline / name
        content = path.read_bytes()
        path.write_bytes(content + b" ")
        assert invoke(link, "replay", baseline, status=2) == "INPUT_CHANGED"
        path.write_bytes(content)
    return elapsed, info["dom"]["workerSha256"]


if __name__ == "__main__":
    if sys.argv[1] == "--measure":
        measure(sys.argv[2])
        sys.exit(0)
    if not __debug__:
        raise RuntimeError("Run with Python assertions enabled")
    cycles = 1000 if "--qualify" in sys.argv else 16
    identities = set()
    layouts = ("single",) if "--single" in sys.argv else ("companion", "embedded", "single")
    for kind in layouts:
        archive = Path(f"skrape-{kind}-{sys.argv[1]}.tar.gz")
        with tempfile.TemporaryDirectory(prefix="skrape cli ") as temp:
            path = Path(temp).resolve()
            verify(archive, path)
            if kind == "single":
                manifest = json.loads(Path("manifest.json").read_bytes())
                assert hashlib.sha256(archive.read_bytes()).hexdigest() == manifest["sha256"]
            elapsed, identity = check(path, kind)
            identities.add(identity)
            print(kind, "archive bytes", archive.stat().st_size, "first extraction ms", round(elapsed * 1000))
    assert len(identities) == 1
    print("Offline layouts, single executable, sessions, cancellation, integrity, cleanup and replay passed")
