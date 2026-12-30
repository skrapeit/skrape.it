"""One terminal, two independent foreground sessions. Python 3, no dependencies."""
from contextlib import contextmanager
import json
from pathlib import Path
import subprocess
import sys

HERE = Path(__file__).resolve().parent


@contextmanager
def session(binary):
    command = [
        binary, "session", HERE / "shop-b.html", "--jsonl",
        "--recipe", HERE / "shop-b-recipe.json", "--plan", HERE / "shop-b.json",
        "--param", "region=DE",
    ]
    with subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          text=True, encoding="utf-8") as process:
        handle = {}

        def send(op, **args):
            print(json.dumps({"op": op, **handle, **args}), file=process.stdin, flush=True)
            line = process.stdout.readline()
            if not line:
                raise RuntimeError("Session ended without a reply")
            result = json.loads(line)
            if "code" in result:
                raise RuntimeError(result["code"])
            handle.update(session=result["session"], ifRevision=result["revision"])
            return result

        send("open")
        yield send
        send("close")
    if process.returncode:
        raise RuntimeError(f"Session exited with status {process.returncode}")


def select_phone(send):
    for step in range(1, 6):
        send("act", step=step)


def compare(binary):
    with session(binary) as second:
        with session(binary) as first:
            select_phone(first)
            selected = first("extract")
            untouched = second("extract")
            if selected["session"] == untouched["session"]:
                raise RuntimeError("Expected distinct sessions")
            print("A after selection", selected["rows"][0]["cents"])
            print("B before selection", untouched["rows"][0]["cents"])
        select_phone(second)
        print("B after A closed", second("extract")["rows"][0]["cents"])


if __name__ == "__main__":
    compare(Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else HERE / "skrape")
