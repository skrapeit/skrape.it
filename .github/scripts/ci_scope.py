"""Use the checked-out PR merge, including both names of every rename."""
import os
import re
import subprocess
from pathlib import Path

import check_reports


def report(path):
    # Other Markdown files can be package inputs, e.g. gradle/target-docs/README.md.
    if path in (check_reports.CASES_CSV, check_reports.RUNS_CSV):
        return True
    name = path.as_posix()
    if name.startswith(("docs/", ".github/ISSUE_TEMPLATE/")):
        return path.suffix == ".md"
    if re.fullmatch(r"(browser|cli|examples|extension)/[^/]+/README\.md", name):
        return True
    return name in {
        "README.md", "CONTRIBUTE.md", "AGENTS.md", ".agents/skills/skrapeit-kotlin/SKILL.md",
        "browser/dom/reference.md", "browser/dom/portable/README.md",
        "cli/README.md", "cli/dom/session.md", "cli/http/listings.md",
        "cli/contracts/studio/README.md", "cli/examples/four-shops/README.md",
        "examples/README.md", "examples/browser-poc/benchmark.md", "examples/browser-poc/browser-comparison.md",
        "html-parser/README.md", "html-parser/measurements/README.md", "skills/skrapeit/SKILL.md",
        "tools/cli-evaluation/README.md", "tools/parser-conformance/README.md",
    }


def changed_files(base):
    parent = subprocess.run(["git", "rev-parse", "--verify", "HEAD^1"], capture_output=True, text=True)
    if parent.returncode or parent.stdout.strip() != base:
        print("Cannot confirm the PR base. Running full CI.")
        return []
    diff = subprocess.check_output(["git", "diff", "--no-renames", "--name-only", "-z", "HEAD^1", "HEAD"])
    return [Path(os.fsdecode(path)) for path in diff.split(b"\0") if path]


def reports_only(paths):
    return bool(paths) and all(report(path) for path in paths)


if __name__ == "__main__":
    files = changed_files(os.environ["BASE_SHA"])
    if reports_only(files):
        print(f"Only documentation or reports changed ({len(files)} paths).")
        with open(os.environ["GITHUB_OUTPUT"], "a") as output:
            print("reports_only=true", file=output)
    else:
        print("Running the full build and platform tests.")
