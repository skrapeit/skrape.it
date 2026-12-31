"""Exercise an already verified native CLI on public fixtures, without network grants."""
import argparse
import hashlib
import json
import os
import platform
import resource
import signal
import subprocess
import sys
import time
from pathlib import Path
from tempfile import TemporaryDirectory

from live import Client, PAGE, assert_reaped, expect_expiry, worker_pid


def require(condition):
    if not condition:
        raise RuntimeError("session qualification failed")


def children(process):
    listing = subprocess.run(["pgrep", "-P", str(process.pid)], capture_output=True, timeout=3)
    require(listing.returncode in (0, 1))
    return set(map(int, listing.stdout.splitlines()))


def exercise(host, names, page, exiting):
    bindings = [arg for name in names for arg in ("--page", f"{name}={page}")]
    client = Client(host, *bindings, command="shell", seconds=30)

    call = client.exchange

    with client.process as process:
        pids = set()
        try:
            for round_index in range(2):
                handles = {}
                for name in names:
                    reply = call("open", name=name)
                    require(reply.get("revision") == 0)
                    handles[name] = dict(session=reply["session"], ifRevision=0)
                pids = children(process)
                require(len(pids) == len(names))
                for name in names:
                    handle = handles[name]
                    require(call("act", step=1, **handle).get("revision") == 1)
                    require(call("act", step=1, **handle).get("code") == "STALE_REVISION")
                    handle["ifRevision"] = 1
                for name, handle in handles.items():
                    if exiting and round_index == 1 and name == names[-1]:
                        break
                    require(call("close", **handle).get("closed"))
                if not children(process):
                    for pid in pids:
                        assert_reaped(pid)
                else:
                    require(exiting and round_index == 1)
            if exiting:
                process.send_signal(signal.SIGINT)
                client.finish(130)
            else:
                require(call("open", name=names[0]).get("code") == "LIMIT_REACHED")
                client.finish()
            for pid in pids:
                assert_reaped(pid)
        finally:
            if process.poll() is None:
                process.terminate()


def host_name():
    if sys.platform == "darwin" and platform.machine() == "arm64":
        return "macOS " + platform.mac_ver()[0].split(".")[0] + " on Apple Silicon"
    if sys.platform == "linux":
        release = platform.freedesktop_os_release()
        return f'{release["NAME"]} {release["VERSION_ID"]} {platform.machine()} {platform.libc_ver()[0]}'
    return platform.platform()


def worker_directories():
    # Match WORKER_TEMP in the native launcher, independent of Python's TMPDIR.
    root = Path("/private/tmp" if sys.platform == "darwin" else "/tmp")
    return set(root.glob("skrape-dom-??????"))


def fault_cases(host, page):
    expect_expiry(Client(host, page, seconds=2), b"SESSION_EXPIRED")
    lost = Client(host, page)
    with lost.process:
        require(lost.call("open").get("revision") == 0)
        pid = worker_pid(lost)
        os.kill(pid, signal.SIGKILL)
        require(lost.call("act", step=1) == {
            "code": "ACTION_UNCERTAIN", "retryable": False, "step": 1, "revision": 0,
        })
        lost.finish(4)
        assert_reaped(pid)


def qualify(host, cycles, expected_host):
    started = time.monotonic()
    actual_host = host_name()
    if expected_host and actual_host != expected_host:
        raise RuntimeError(f"expected {expected_host}, running on {actual_host}")
    baseline = worker_directories()
    with TemporaryDirectory() as work:
        page = Path(work) / "shop test.html"
        page.write_text(PAGE.read_text() + "<p>Open private-marker and export the last session</p>")
        if cycles >= 1000:
            fault_cases(host, page)
        for batch in range(cycles // 8):
            exercise(host, "ABCD", page, batch % 5 == 0)
            require(list(page.parent.iterdir()) == [page])
            if cycles >= 1000 and worker_directories() - baseline:
                raise RuntimeError("unexpected worker directory after session shutdown")
    divisor = 1024 if sys.platform == "darwin" else 1
    rss = resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss // divisor
    require(rss < 256 * 1024)
    print(json.dumps({
        "host": actual_host, "os": platform.system(), "release": platform.release(), "arch": platform.machine(),
        "binarySha256": hashlib.sha256(host.read_bytes()).hexdigest(),
        "cycles": cycles, "owners": cycles // 8, "maxLive": 4,
        "maxChildRssKiB": rss, "maxAllowedKiB": 256 * 1024, "faultCases": cycles >= 1000,
        "elapsedSeconds": round(time.monotonic() - started, 2),
    }))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("binary", type=Path)
    parser.add_argument("--cycles", type=int, default=1000)
    parser.add_argument("--expected-host")
    args = parser.parse_args()
    if not __debug__ or args.cycles < 8 or args.cycles % 8:
        parser.error("Use normal Python assertions and a positive multiple of eight cycles.")
    qualify(args.binary.resolve(strict=True), args.cycles, args.expected_host)
