"""Use the checked-out PR merge, including both names of every rename."""
import os
import subprocess
from pathlib import Path

import check_reports


def report(path):
    # Other Markdown files can be package inputs, e.g. gradle/target-docs/README.md.
    return path in {
        Path("README.md"), Path("CONTRIBUTE.md"),
        Path("examples/browser-poc/README.md"), Path("examples/browser-poc/benchmark.md"),
        Path("examples/browser-poc/browser-comparison.md"),
        check_reports.CASES_CSV, check_reports.RUNS_CSV,
    } or (path.parts[0] == "docs" and path.suffix == ".md")


def changed_files(base):
    parent = subprocess.run(["git", "rev-parse", "--verify", "HEAD^1"], capture_output=True, text=True)
    if parent.returncode or parent.stdout.strip() != base:
        print("Cannot confirm the PR base. Running full CI.")
        return []
    diff = subprocess.check_output(["git", "diff", "--no-renames", "--name-only", "-z", "HEAD^1", "HEAD"])
    return [Path(os.fsdecode(path)) for path in diff.split(b"\0") if path]


def reports_only(paths):
    reports = [path for path in paths if report(path)]
    check_reports.check(reports)
    return bool(paths) and len(paths) == len(reports)


if __name__ == "__main__":
    files = changed_files(os.environ["BASE_SHA"])
    if reports_only(files):
        print(f"Checked {len(files)} documentation or report paths.")
        with open(os.environ["GITHUB_OUTPUT"], "a") as output:
            print("reports_only=true", file=output)
    else:
        print("Running the full build and platform tests.")
