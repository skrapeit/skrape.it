import json
import sys
from pathlib import Path
from urllib.request import urlopen


profile_url = (
    "https://raw.githubusercontent.com/moby/profiles/"
    "9ee3204f0d0cfa19ca2c6a7b0fcf5a2b353954ae/seccomp/default.json"
)

with urlopen(profile_url, timeout=30) as source:
    profile = json.load(source)

# Apply Playwright's user namespace allowance to the Docker baseline.
profile["syscalls"].append({
    "names": ["clone", "setns", "unshare"],
    "action": "SCMP_ACT_ALLOW",
})
Path(sys.argv[1]).write_text(json.dumps(profile) + "\n", encoding="utf-8")
