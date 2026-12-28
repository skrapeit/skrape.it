"""Optional local transcript measurement. Use tiktoken 0.14.0 with o200k_base cached."""

import json
from pathlib import Path
import signal
import subprocess
import sys
from threading import Thread
from http.server import ThreadingHTTPServer

import tiktoken

from live import EXPECTED, PLAN, RECIPE, REQUESTS, RULES, Client, Shop


def sample(host, origin):
    source = ["--url", origin + "/shop", "--allow-network"]
    steps = ["extract", "--engine", "dom", *source, *RECIPE, *PLAN]
    batch = subprocess.run([host, *steps], input=b"", capture_output=True, check=True, timeout=25)
    assert json.loads(batch.stdout)["results"][0]["rows"] == [EXPECTED]
    pattern = [(RULES, None), ("/shop", None), ("/cart/quote", "cart=42")]
    assert REQUESTS == pattern
    REQUESTS.clear()

    class Metered(Client):
        def reply(self):
            value = super().reply()
            frames.append(json.dumps(value, separators=(",", ":"), ensure_ascii=False) + "\n")
            return value

    frames = []
    client = Metered(host, *source)
    client.call("open")
    client.call("inspect")
    for step in range(1, 6):
        assert client.call("act", step=step)["revision"] == step
    assert client.call("extract")["rows"] == [EXPECTED]
    client.call("close")
    client.finish()
    assert REQUESTS == pattern
    REQUESTS.clear()
    assert sum(len(line.encode()) for line in frames) == client.received
    yield "batch", 0, [batch.stdout.decode()]
    yield "live", client.sent, frames


if __name__ == "__main__":
    signal.alarm(90)
    tokenizer = tiktoken.get_encoding("o200k_base")
    with ThreadingHTTPServer(("127.0.0.1", 0), Shop) as service:
        thread = Thread(target=service.serve_forever, daemon=True)
        thread.start()
        try:
            for _ in range(5):
                for name, sent, replies in sample(Path(sys.argv[1]).resolve(), f"http://offer.invalid:{service.server_port}"):
                    print(name, "stdin", sent, "stdout", sum(len(r.encode()) for r in replies),
                          "reply tokens", sum(len(tokenizer.encode_ordinary(r)) for r in replies))
        finally:
            service.shutdown()
            thread.join()
