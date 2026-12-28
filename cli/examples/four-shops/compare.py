"""Reference consumer of skrape v1. The application owns the shopping policy."""

import argparse
import json
import os
from pathlib import Path
import stat
import subprocess
import sys


from jsonschema import ValidationError
from policy import REQUIRED, TARGETS, cents, decide

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "contracts"))
from skrape_wire import check_response, decode


FIXTURES = Path(__file__).with_name("fixtures")


def validate(data, exit_code):
    response = decode(data)
    check_response(response, list(TARGETS))
    summary, records = response["summary"], response["results"]
    if summary["exit"] != exit_code:
        raise ValueError("exit mismatch")
    return summary, records


def verify_decision(path, report):
    with open(path, "rb", opener=lambda name, flags: os.open(name, flags | os.O_NOFOLLOW | os.O_NONBLOCK)) as file:
        info = os.fstat(file.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_size > 8 * 1024 * 1024:
            raise ValueError("invalid comparison file")
        saved = decode(file.read(8 * 1024 * 1024 + 1))
        if json.dumps(saved, sort_keys=True) != json.dumps(report, sort_keys=True):
            raise ValueError("policy, run or decision changed")


def compare(binary, job=FIXTURES / "job.json", *, save=None, replay=None):
    if replay is not None:
        args = ["replay", replay, "--offline"]
    else:
        args = ["run", job]
        if save is not None:
            args.extend(["--save", save, "--save-inputs"])
    process = subprocess.run([binary, *args], capture_output=True, timeout=30, stdin=subprocess.DEVNULL)
    if process.returncode not in (0, 3, 4) or not process.stdout:
        raise ValueError("skrape could not evaluate the job or verify the saved run")
    summary, records = validate(process.stdout, process.returncode)
    offers = [decide(item) for item in records]
    confirmed = [item for item in offers if item["decision"] == "confirmed"]
    minimum = min((item["deliveredCents"] for item in confirmed), default=None)
    winners = [item["source"] for item in confirmed if item["deliveredCents"] == minimum]
    report = {
        "policyVersion": 1, "run": summary["run"], "extractionExit": summary["exit"],
        "requested": {"model": "Nova X1 black 256 GB", "shopIds": TARGETS, **REQUIRED},
        "cheapestConfirmed": winners, "offers": offers,
    }
    if replay is not None:
        verify_decision(replay / "comparison.json", report)
    elif save is not None:
        with (save / "comparison.json").open("x", encoding="utf-8") as file:
            json.dump(report, file)
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--binary", default="skrape")
    parser.add_argument("--job", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--save", type=Path, help="retain the full HTML in a new private directory")
    mode.add_argument("--replay", type=Path, help="verify a previous run offline")
    args = parser.parse_args()
    if args.replay and args.job:
        parser.error("--replay takes its rules from the archive")
    try:
        report = compare(args.binary, args.job or FIXTURES / "job.json", save=args.save, replay=args.replay)
    except (OSError, ValidationError, ValueError, KeyError, TypeError, subprocess.TimeoutExpired) as error:
        print(f"Comparison unavailable ({type(error).__name__})", file=sys.stderr)
        return 2
    print(json.dumps(report, indent=2))
    if not report["cheapestConfirmed"]:
        return 4
    return 3 if any(x["decision"] == "unresolved" for x in report["offers"]) else 0


if __name__ == "__main__":
    sys.exit(main())
