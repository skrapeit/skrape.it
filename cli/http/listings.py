"""Two-page vacancy comparison on a loopback-only Native test build."""
from hashlib import sha256
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from threading import Thread
from time import sleep, monotonic

PAGE_BYTES = 1024 * 1024
COMMAND = Path(sys.argv[1]).resolve()
REQUESTS = []
PAGES = {}
RULE = {"recipeVersion": 1, "selector": "article", "expectRows": "many", "fields": [
    {"key": "id", "attr": "data-id", "css": "", "expect": "one"},
    {"key": "title", "css": "", "expect": "one"},
]}
FIRST = "/jobs"
SECOND = "/jobs?page=2"
ROBOTS = "/robots.txt"
END = '<span id="end"></span>'
CLOSED = '<article data-id="10">Editor</article>'
CURRENT = '<article data-id="11">Engineer</article>'
NEW = '<article data-id="12">Designer</article>'


def link(url):
    return f'<a rel="next" href="{url}">More</a>'


BEFORE = {FIRST: CLOSED + CURRENT + link(SECOND), SECOND: CURRENT + END}
AFTER = {FIRST: NEW + CURRENT + link(SECOND), SECOND: CURRENT + END}


class Careers(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        REQUESTS.append(self.path)
        if self.path == ROBOTS:
            body = "User-agent: *\nDisallow: /private\n"
        elif self.path == "/redirect":
            self.send_response(302)
            self.send_header("Location", "https://elsewhere.invalid/leak")
            self.end_headers()
            return
        elif self.path == "/slow":
            sleep(4)
            return
        elif self.path not in PAGES:
            self.send_error(503)
            return
        else:
            body = PAGES[self.path]
        data = body.encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/html")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def captures(root, name, origin, pages):
    entries = []
    for index, (address, body) in enumerate(reversed(list(pages.items()))):
        file = f"{name}-{index}.html"
        (root / file).write_text(body)
        entries.append({"file": file, "url": origin + address})
    (root / name).write_text(json.dumps({"listingVersion": 1, "start": origin + FIRST, "pages": entries}))


def check(root, origin):
    (root / "jobs.json").write_text(json.dumps(RULE))
    captures(root, "old", origin, BEFORE)

    def visit(pages, *flags, local=False, reason=None, reject=None, baseline="old"):
        REQUESTS.clear()
        PAGES.clear()
        PAGES.update(pages)
        args = [COMMAND, "listing", "--recipe", "jobs.json", "--key", "id",
                "--next", "a[rel=next]", "--end", "#end", "--against", baseline]
        if local:
            captures(root, "now", origin, pages)
            args += ["--captures", "now"]
        else:
            args += ["--url", origin + FIRST, "--allow-network"]
        process = subprocess.run([*args, *flags], cwd=root, capture_output=True, timeout=12,
                                 env={"PATH": "", "HOME": str(root), "NO_PROXY": "*"})
        if reject:
            assert process.returncode == 2 and not process.stdout and not REQUESTS, process
            assert json.loads(process.stderr)["code"] == reject, process.stderr
            return
        assert not process.stderr, process.stderr[:200]
        result = json.loads(process.stdout)
        assert not local or not REQUESTS
        if reason:
            current = result["current"]
            assert process.returncode == result["exit"] == 3, result
            assert result["comparison"] == "partial" and not current["complete"], result
            assert current["reason"] == reason and "count" not in current, result
            assert all(item["kind"] == "added" for item in result["changes"])
        else:
            assert process.returncode == result["exit"] == 0, result
        assert result["current"]["requests"] == len(REQUESTS), (REQUESTS, result)
        return result

    local = visit(AFTER, local=True)
    live = visit(AFTER)
    assert REQUESTS == [ROBOTS, FIRST, ROBOTS, SECOND]
    assert live["changes"] == local["changes"]
    assert [(c["kind"], c["identity"]) for c in live["changes"]] == [("removed", "10"), ("added", "12")]
    result = live["current"]
    assert result["count"] == 2 and result["rows"] == local["current"]["rows"]
    for page, source in zip(result["pages"], AFTER.values()):
        assert page["sha256"] == sha256(source.encode()).hexdigest()
    assert [row["evidence"] for page in result["pages"] for row in page["observations"]
            if row["identity"] == "11"] == ["page1/2/id/1", "page2/1/id/1"]
    print("Two pages,", result["requests"], "requests,", result["decodedBytes"], "decoded bytes,",
          len(json.dumps(live, separators=(",", ":")).encode()), "JSON bytes")

    for offline in (True, False):
        assert visit({FIRST: CURRENT + CLOSED + link(SECOND), SECOND: END},
                     local=offline)["comparison"] == "unchanged"
        changed = visit({FIRST: CLOSED + CURRENT.replace("Engineer", "Writer") + END}, local=offline)
        assert [(c["kind"], c["identity"]) for c in changed["changes"]] == [("changed", "11")]
        partial = visit({FIRST: AFTER[FIRST]}, local=offline, reason="INPUT_MISSING" if offline else "HTTP_STATUS")
        assert [c["identity"] for c in partial["changes"]] == ["12"]
        conflict = visit({FIRST: AFTER[FIRST], SECOND: NEW.replace("Designer", "Chef") + END},
                         local=offline, reason="CONFLICTING_ID")
        assert not conflict["changes"] and conflict["current"]["conflicts"] == ["12"]
        assert [r["id"] for r in conflict["current"]["rows"]] == ["11"]
        mixed = NEW.replace("Designer", "Chef") + '<article>Job</article>' + END
        conflict = visit({FIRST: AFTER[FIRST], SECOND: mixed}, local=offline, reason="MISSING_ATTRIBUTE")
        assert not conflict["changes"] and conflict["current"]["conflicts"] == ["12"]
        assert conflict["current"]["pages"][1]["observations"][0]["identity"] == "12"
        duplicate = NEW.replace("Designer", "x" * 4097)
        unresolved = visit({FIRST: AFTER[FIRST], SECOND: duplicate + END}, local=offline, reason="LIMIT_REACHED")
        assert not unresolved["changes"] and unresolved["current"]["unresolved"] == ["12"]
        many = visit({FIRST: NEW + link(SECOND) * 101}, local=offline, reason="LIMIT_REACHED")
        assert "nextMatches" not in many["current"]["pages"][0] and many["changes"][0]["identity"] == "12"
        visit({FIRST: CURRENT + link(FIRST)}, local=offline, reason="CYCLE")
        visit({FIRST: CURRENT + '<a href="/private">Other</a>'}, local=offline, reason="AMBIGUOUS_COVERAGE")
        visit({FIRST: link(SECOND) * 2}, local=offline, reason="AMBIGUOUS_COVERAGE")
        visit({FIRST: link(SECOND) + END}, local=offline, reason="AMBIGUOUS_COVERAGE")
        visit({FIRST: END * 2}, local=offline, reason="AMBIGUOUS_COVERAGE")
        visit({FIRST: link("https://elsewhere.invalid/jobs")}, local=offline, reason="DENIED")
        visit({FIRST: link("/jobs?secret=hidden")}, local=offline, reason="DENIED")
        visit({FIRST: "a" * (PAGE_BYTES + 1)}, local=offline, reason="LIMIT_REACHED")
        chain = {FIRST: link("/b"), "/b": link("/c"), "/c": link("/d"), "/d": link("/fifth")}
        visit(chain, local=offline, reason="LIMIT_REACHED")
        assert offline or len(REQUESTS) == 8
        padded = {path: data.ljust(PAGE_BYTES) for path, data in AFTER.items()}
        assert visit(padded, local=offline)["current"]["decodedBytes"] == 2 * PAGE_BYTES
        overflow = visit({FIRST: link(SECOND).ljust(PAGE_BYTES), SECOND: link("/c").ljust(PAGE_BYTES - 1), "/c": END},
                         local=offline, reason="LIMIT_REACHED")
        last = overflow["current"]["pages"][-1]
        assert last["url"] == origin + "/c" and last["reason"] == "LIMIT_REACHED"
        assert offline or last["capture"]["requests"] == 2 and last["capture"]["status"] == 200

    for href in ["//elsewhere.invalid/jobs", "http://offer.invalid:1/jobs", "/jobs#part"]:
        visit({FIRST: link(href)}, reason="DENIED")
        assert REQUESTS == [ROBOTS, FIRST]
    visit({FIRST: link("/redirect")}, reason="REDIRECT")
    assert REQUESTS == [ROBOTS, FIRST, ROBOTS, "/redirect"]
    visit({FIRST: link("/private")}, reason="ROBOTS")
    assert REQUESTS == [ROBOTS, FIRST, ROBOTS]
    visit({FIRST: END}, "--timeout-ms", "20001", reject="INVALID_LIMIT")
    tick = monotonic()
    delayed = visit({FIRST: link("/slow")}, "--timeout-ms", "1000", reason="TIMEOUT")
    assert delayed["current"]["pages"][-1]["url"] == origin + "/slow"
    assert monotonic() - tick < 3 and REQUESTS == [ROBOTS, FIRST, ROBOTS, "/slow"]
    print("Listing identity, coverage, limits and HTTP policy passed")


with TemporaryDirectory() as tmp, ThreadingHTTPServer(("127.0.0.1", 0), Careers) as server:
    Thread(target=server.serve_forever, daemon=True).start()
    try:
        check(Path(tmp), f"http://offer.invalid:{server.server_port}")
    finally:
        server.shutdown()
