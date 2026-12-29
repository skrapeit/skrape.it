#!/usr/bin/env python3
"""Check one or more like-for-like worker trials. Write a summary CSV to stdout."""
import csv
import itertools
import math
import sys
from collections import Counter, defaultdict
from pathlib import Path

ARMS = ("DEFAULT", "COLD", "READY")
CASES = [(page, width, width * factor)
         for page in ("STATIC", "SCRIPT") for width in (1, 2) for factor in (1, 4)]
KEY = ("round", "page", "width", "jobs", "arm")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def groups(path):
    result = defaultdict(list)
    with path.open(newline="") as stream:
        for record in csv.DictReader(stream):
            row = {k: v if k in ("page", "arm", "status") else int(v) if v else None
                   for k, v in record.items()}
            key = tuple(row[k] for k in KEY)
            require(all(v >= 0 for v in row.values() if isinstance(v, int)), f"Negative value {key}")
            result[key].append(row)
    return result


def checked(folder, rounds):
    bursts = groups(folder / "bursts.csv")
    requests = groups(folder / "requests.csv")
    workers = groups(folder / "workers.csv")
    expected = {(r, *case, arm) for r in range(rounds + 1) for case in CASES for arm in ARMS}
    require(bursts.keys() == requests.keys() == expected, "Missing or unexpected bursts")
    require(workers.keys() == {k for k in expected if k[-1] != "DEFAULT"}, "Missing or unexpected worker data")
    orders = defaultdict(list)
    data = defaultdict(lambda: ([], [], []))
    for key, rows in bursts.items():
        r, page, width, count, arm = key
        require(len(rows) == 1 and rows[0]["status"] == "pass", f"Failed or duplicate burst {key}")
        row = rows[0]
        require(row["remainingChildren"] == 0, f"Unreaped process {key}")
        require(row["idleChildren"] == (width if arm == "READY" else 0), f"Wrong idle supply {key}")
        if row["samples"] == 0:
            require(row["peakChildren"] is None, f"Peak without a sample {key}")
        else:
            require(row["peakChildren"] is not None, f"Missing child count {key}")
            require(row["peakChildren"] <= width, f"Process limit exceeded {key}")
        require(row["incomplete"] <= row["samples"], f"Wrong sample count {key}")
        require(row["setupNs"] + row["activeNs"] + row["refillNs"] <= row["totalNs"], f"Bad clock {key}")
        require(len(requests[key]) == count, f"Missing completion {key}")
        require(all(0 < x["completionNs"] <= row["activeNs"] for x in requests[key]), f"Bad completion {key}")
        if arm != "DEFAULT":
            require(len(workers[key]) == count, f"Missing worker timing {key}")
            fields = ("queueNs", "waitForReadyNs", "launchNs", "idleNs")
            require(all(x.get(field) is not None for x in workers[key] for field in fields),
                    f"Incomplete timing {key}")
            require(all(x["launchNs"] > 0 for x in workers[key]), f"Missing launch {key}")
            if arm == "COLD":
                require(all(x["idleNs"] == 0 for x in workers[key]), f"Unexpected cold idle time {key}")
        if r:
            orders[r, page, width, count].append(arm)
            b, q, w = data[page, width, count, arm]
            b.append(row)
            q.extend(requests[key])
            w.extend(workers.get(key, ()))
    for case in CASES:
        actual = Counter(tuple(orders[(r, *case)]) for r in range(1, rounds + 1))
        require(actual == {order: rounds // 6 for order in itertools.permutations(ARMS)}, "Unbalanced order")
    return data


def values(rows, key):
    return [r[key] for r in rows if r[key] is not None]


def rank(rows, key, p=50):
    samples = sorted(values(rows, key))
    return samples[math.ceil(len(samples) * p / 100) - 1] if samples else None


def ms(rows, key, p=50):
    value = rank(rows, key, p)
    return round(value / 1e6, 6) if value is not None else None


def summary(bursts, requests, workers):
    def throughput(field):
        return round(len(requests) * 1e9 / sum(values(bursts, field)), 2)
    return [
        len(bursts), len(requests), ms(requests, "completionNs"), ms(requests, "completionNs", 95),
        ms(bursts, "setupNs"), ms(bursts, "activeNs"), ms(bursts, "refillNs"), ms(bursts, "totalNs"),
        throughput("activeNs"), throughput("totalNs"), ms(workers, "queueNs"), ms(workers, "queueNs", 95),
        ms(workers, "waitForReadyNs"), ms(workers, "launchNs"), ms(workers, "idleNs"),
        rank(bursts, "idleChildren"), rank(bursts, "idleChildKiB"), rank(bursts, "idleTreeKiB"),
        max(values(bursts, "peakChildKiB"), default=None), max(values(bursts, "peakTreeKiB"), default=None),
        sum(values(bursts, "samples")), sum(values(bursts, "incomplete")),
    ]


def main(args):
    require(len(args) >= 2, "Pass the expected round count and each trial output directory")
    rounds = int(args[0])
    require(rounds in range(6, 61, 6), "Expected complete six-order cycles")
    paths = [Path(arg) for arg in args[1:]]
    require(len({p.resolve() for p in paths}) == len(paths), "Duplicate directory")
    runs = [checked(path, rounds) for path in paths]
    output = csv.writer(sys.stdout, lineterminator="\n")
    output.writerow(("run,page,width,jobs,arm,bursts,passed,p50Ms,p95Ms,setupP50Ms,activeP50Ms,refillP50Ms,"
                     "totalP50Ms,activePerSecond,totalPerSecond,queueP50Ms,queueP95Ms,waitForReadyP50Ms,"
                     "launchP50Ms,idleP50Ms,idleChildren,idleChildKiB,idleTreeKiB,peakChildKiB,peakTreeKiB,"
                     "samples,incomplete").split(","))
    for number, run in enumerate(runs, 1):
        for case in CASES:
            for arm in ARMS:
                output.writerow([number, *case, arm, *summary(*run[(*case, arm)])])


if __name__ == "__main__":
    main(sys.argv[1:])
