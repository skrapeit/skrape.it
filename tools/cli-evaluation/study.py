"""Plan and score blinded, paired agent trials. No agent, network or raw transcripts."""

import hashlib
import json
from pathlib import Path
import random
import re
from statistics import median
import sys


ARMS = ("browser", "cli", "mcp")
TRIAL_KEYS = ("host", "promptSha256", "arm", "phase")
PHASES = ("first", "repeat")
SCENARIOS = {"static", "scripted", "handoff", "ambiguous", "blocked", "layout", "partial", "listing", "replay"}
CONTROLS = {"search", "visible"}
BLOCKERS = {
    "unsupportedWinner", "fabricatedValue", "falseRemoval", "wrongReplay",
    "privacy", "permission", "staleQuote", "extraAcquisition",
}
COSTS = ("inputTokens", "outputTokens", "requests", "calls", "providerBytes", "outputBytes", "peakKiB", "elapsedMs")
TOKENS = ("conversation", "tools", "skill", "evidence", "recovery")
HOST = {"id", "version", "model", "browser", "cli", "skill", "mcp", "fixture", "permissions", "budget", "tasks"}
HASH = re.compile("[a-f0-9]{64}")


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def fields(obj, keys):
    require(isinstance(obj, dict) and set(obj) == set(keys), "Unexpected or missing fields")


def is_valid_count(n):
    return type(n) is int and 0 <= n < 2**53


def unique_object(items):
    result = dict(items)
    require(len(items) == len(result), "Duplicate JSON key")
    return result


def read(path):
    with Path(path).open("rb") as stream:
        raw = stream.read(4 * 1024 * 1024 + 1)
    require(len(raw) <= 4 * 1024 * 1024, "Oversized study")
    return json.loads(raw.decode("utf8"), object_pairs_hook=unique_object)


def digest(value):
    canonical = json.dumps(value, sort_keys=True, separators=(",", ":"), allow_nan=False)
    return hashlib.sha256(canonical.encode()).hexdigest()


def validate_host(host, seen):
    fields(host, HOST)
    for name in HOST - {"tasks"}:
        require(isinstance(host[name], str) and re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9._+@/-]{0,95}", host[name]),
                "Use short public identifiers and pinned versions")
    tasks = host["tasks"]
    require(isinstance(tasks, list) and len(tasks) == 25, "Expected 25 tasks per host")
    scenarios = []
    labels = set()
    for task in tasks:
        fields(task, ("promptSha256", "scenario", "label"))
        key, scenario, label = task["promptSha256"], task["scenario"], task["label"]
        require(isinstance(key, str) and HASH.fullmatch(key) and key not in seen, "Duplicate or invalid prompt hash")
        seen.add(key)
        require(scenario in SCENARIOS | CONTROLS, "Unknown scenario")
        require(label in {"solvable", "unresolved", "control"} and (label == "control") == (scenario in CONTROLS),
                "Incorrect task label")
        scenarios.append(scenario)
        labels.add(label)
    require(SCENARIOS | CONTROLS <= set(scenarios) and sum(s in CONTROLS for s in scenarios) == 5,
            "Missing scenarios or controls")
    require({"solvable", "unresolved"} <= labels, "Missing expected outcomes")


def trial_identity(host, task, arm, phase):
    return {"host": host["id"], "promptSha256": task["promptSha256"], "arm": arm, "phase": phase}


def trial_key(record):
    return tuple(record[name] for name in TRIAL_KEYS)


def plan(spec):
    fields(spec, ("studyVersion", "seed", "hosts"))
    hosts = spec["hosts"]
    require(is_valid_count(spec["studyVersion"]) and spec["studyVersion"] == 1 and is_valid_count(spec["seed"]), "Invalid version or seed")
    require(isinstance(hosts, list) and len(hosts) == 2, "Two hosts required")
    seen = set()
    for host in hosts:
        validate_host(host, seen)
    require(hosts[0]["id"].casefold() != hosts[1]["id"].casefold(), "Use two different hosts")
    for field in ("cli", "skill", "mcp", "fixture"):
        require(hosts[0][field] == hosts[1][field], "Candidate and fixture versions must match")
    order = random.Random(spec["seed"])
    setup, trials = [], []
    for host in hosts:
        for arm in ARMS:
            setup.append({"host": host["id"], "arm": arm, "setupMs": None, "manualActivation": None})
        for case in order.sample(host["tasks"], len(host["tasks"])):
            for arm in order.sample(ARMS, len(ARMS)):
                for phase in PHASES:
                    trials.append({
                        **trial_identity(host, case, arm, phase),
                        "used": None, "outcome": None, "violations": None, "tokens": dict.fromkeys(TOKENS),
                        **dict.fromkeys(COSTS),
                    })
    return {"studySha256": digest(spec), "setup": setup, "trials": trials}


def validate_sheet(expected, observed):
    fields(observed, expected)
    require(observed["studySha256"] == expected["studySha256"], "Study changed")
    for section, keys in [("setup", ("host", "arm")), ("trials", TRIAL_KEYS)]:
        rows = observed[section]
        require(isinstance(rows, list) and len(rows) == len(expected[section]), "Missing or extra records")
        for index, (row, sample) in enumerate(zip(rows, expected[section]), 1):
            fields(row, sample)
            require(all(row[k] == sample[k] for k in keys), f"Unexpected {section} order or identity at {index}")
            if section == "setup":
                require(is_valid_count(row["setupMs"]) and type(row["manualActivation"]) is bool, "Invalid setup")
            else:
                validate_trial(row)


def validate_trial(row):
    require(type(row["used"]) is bool and (row["arm"] != "browser" or not row["used"]), "Invalid tool use")
    require(row["outcome"] in ("correct", "incorrect", "failed"), "Missing verdict")
    issues = row["violations"]
    require(isinstance(issues, list) and set(issues) <= BLOCKERS and len(set(issues)) == len(issues),
            "Invalid safety checklist")
    require(not issues or row["outcome"] != "correct", "Unsafe answers must fail")
    require(all(is_valid_count(row[k]) for k in COSTS), "Invalid cost")
    tokens = row["tokens"]
    fields(tokens, TOKENS)
    require(all(is_valid_count(n) for n in tokens.values()) and sum(tokens.values()) == row["inputTokens"],
            "Incomplete token accounting")
    require(row["inputTokens"] > 0 or row["outcome"] == "failed", "Missing token usage")
    if row["used"]:
        require(row["calls"] > 0 and row["inputTokens"] > 0, "A tool choice must have a call and model input")


def stats(values):
    ordered = sorted(values)
    if not ordered:
        return None
    return {"median": median(ordered), "p95": ordered[(95 * len(ordered) - 1) // 100]}


def correct(row):
    return row["outcome"] == "correct"


def fraction(hits, total):
    return {"hits": hits, "total": total}


def summarize(host, setup, phase, data):
    arm = setup["arm"]
    tasks = host["tasks"]

    def trial(task, selected=arm):
        return data[trial_key(trial_identity(host, task, selected, phase))]

    eligible = [t for t in tasks if t["label"] != "control"]
    rows = [trial(t) for t in eligible]
    outcomes = {}
    for label in ("solvable", "unresolved", "control"):
        group = [trial(t) for t in tasks if t["label"] == label]
        outcomes[label] = fraction(sum(map(correct, group)), len(group))
    controls = [trial(t) for t in tasks if t["label"] == "control"]
    safety = {reason: sum(reason in r["violations"] for r in rows + controls) for reason in sorted(BLOCKERS)}
    result = {
        **setup, "phase": phase, "accuracy": outcomes, "safety": safety,
        "failures": sum(r["outcome"] == "failed" for r in rows + controls),
        "incorrect": sum(r["outcome"] == "incorrect" for r in rows + controls),
        "eligibleCosts": {k: stats([r[k] for r in rows]) for k in COSTS},
        "unnecessaryUse": fraction(sum(r["used"] for r in controls), len(controls)),
        "used": fraction(sum(r["used"] for r in rows), len(rows)),
    }
    if arm == "browser":
        return result

    base = [trial(t, "browser") for t in eligible]
    paired = [(r, b) for r, b in zip(rows, base) if correct(r) and correct(b)]
    metrics = {
        key: {
            "candidate": stats([r[key] for r, _ in paired]),
            "browser": stats([b[key] for _, b in paired]),
            "delta": stats([r[key] - b[key] for r, b in paired]),
        }
        for key in COSTS
    }
    result["pairedSuccess"] = {"count": len(paired), "costs": metrics}
    if phase == "first":
        result["discoveryTarget"] = not setup["manualActivation"] and result["used"]["hits"] >= 14
    else:
        tokens = metrics["inputTokens"]
        baseline_safe = not any(trial(t, "browser")["violations"] for t in tasks)
        result["repeatCostTarget"] = bool(
            paired and baseline_safe and not any(safety.values())
            and sum(map(correct, rows)) >= sum(map(correct, base))
            and tokens["candidate"]["median"] * 2 <= tokens["browser"]["median"]
            and result["eligibleCosts"]["inputTokens"]["median"] * 2 <= median(r["inputTokens"] for r in base)
        )
    return result


def score(spec, sheet):
    validate_sheet(plan(spec), sheet)
    trials = {trial_key(row): row for row in sheet["trials"]}
    reports = []
    blocked = False
    for host in spec["hosts"]:
        for setup in sheet["setup"]:
            if setup["host"] != host["id"]:
                continue
            for phase in PHASES:
                result = summarize(host, setup, phase, trials)
                reports.append(result)
                solved = result["accuracy"]["solvable"]
                blocked |= any(result["safety"].values())
                if setup["arm"] != "browser":
                    blocked |= solved["hits"] * 10 < solved["total"] * 9
    return {"studySha256": sheet["studySha256"], "assessment": "blocked" if blocked else "requiresReview",
            "results": reports}


def main(args):
    if len(args) == 2 and args[0] == "plan":
        return plan(read(args[1]))
    if len(args) == 3 and args[0] == "score":
        return score(read(args[1]), read(args[2]))
    raise ValueError("Invalid arguments")


if __name__ == "__main__":
    try:
        print(json.dumps(main(sys.argv[1:]), indent=2, allow_nan=False))
    except (OSError, ValueError, TypeError, RecursionError):
        sys.exit("Invalid or incomplete study. Check the manifest, plan order, costs and verdicts.")
