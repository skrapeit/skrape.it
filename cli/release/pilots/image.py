"""Verify the Linux pilot by local image ID. Never pull, grant network or relax the sandbox."""
from pathlib import Path
import json
import re
import subprocess
import sys

from stage import digest


def check(image, payload):
    if not re.fullmatch("sha256:[0-9a-f]{64}", image):
        raise ValueError("use a local immutable image ID")
    command = ["docker", "run", "--rm", "--pull=never", "--platform=linux/amd64", "--network=none",
               "--read-only", "--security-opt=no-new-privileges", "--cap-drop=ALL",
               "--tmpfs", "/tmp:rw,exec,nosuid,nodev,size=32m", "--pids-limit=64", "--memory=384m"]

    def invoke(*args, entrypoint=None, status=0):
        override = ["--entrypoint", entrypoint] if entrypoint else []
        r = subprocess.run([*command, *override, image, *args], stdin=subprocess.DEVNULL,
                           capture_output=True, timeout=30)
        if r.returncode != status:
            raise RuntimeError(f"unexpected container status {r.returncode}")
        if entrypoint:
            return r.stdout.decode().split()[0]
        return json.loads(r.stderr if status == 2 else r.stdout)

    if invoke("-u", entrypoint="id") != "65534":
        raise RuntimeError("expected an unprivileged user")
    if invoke("/opt/skrape/skrape", entrypoint="sha256sum") != digest(payload / "skrape"):
        raise RuntimeError("different binary")
    source = "/opt/skrape/shop-b.html"
    raw = invoke("extract", source, "--css", "#offer", "--attr", "data-eur-cents")
    if raw["results"][0]["rows"] != [{"value": "39900"}]:
        raise RuntimeError("static fixture mismatch")
    info = invoke("capabilities", "--json")["dom"]
    args = ["extract", source, "--engine", "dom", "--recipe", "/opt/skrape/shop-b-recipe.json",
            "--plan", "/opt/skrape/shop-b.json", "--param", "region=DE"]
    if info["session"]:
        rows = invoke(*args)["results"][0]["rows"]
        if rows != [{"cents": 48900, "region": "DE", "sku": "BLACK-256-X1"}]:
            raise RuntimeError("DOM fixture mismatch")
    elif info["reason"] != "ISOLATION_UNAVAILABLE" or invoke(*args, status=2)["code"] != "CAPABILITY_UNAVAILABLE":
        raise RuntimeError("unexpected worker failure")
    print(json.dumps({"image": image, "static": True, "dom": info["reason"]}))


if __name__ == "__main__":
    check(sys.argv[1], Path(sys.argv[2]) / "linux-x64/payload")
