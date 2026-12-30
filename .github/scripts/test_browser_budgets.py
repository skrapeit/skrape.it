import io
import json
import subprocess
import sys
import tempfile
import unittest
from decimal import Decimal
from pathlib import Path

import browser_budgets as budgets


def report(second, changes=None):
    """Complete, fast run. Only explicitly changed measured groups can exceed a limit."""
    host = json.loads(budgets.HOST.read_text(encoding="utf-8"))
    host.update(started=f"2026-12-30T12:00:0{second}Z", revision="candidate")
    host["engines"]["dom"]["sha256"] = "d" * 64
    host["artifactSha256"].update({"cdp-2.0.0-SNAPSHOT.jar": "c" * 64, "async-jvm-2.0.0-SNAPSHOT.jar": "a" * 64})
    raw, summary = [], []
    for phase, number, engine, case in budgets.schedule():
        control = case == "missing-selector"
        miss = control and engine == "dom"
        status = ("expected-missing" if miss else "expected-timeout") if control else "pass"
        p50, p95 = (changes or {}).get((engine, case), (1, 1)) if phase == "measured" else (500, 500)
        if control:
            p50 = p95 = 2000
        if number <= 1:
            count = 30 if phase == "measured" else 1
            summary.append(dict(phase=phase, engine=engine, case=case, attempts=count, successes=count,
                                failures=0, timeouts=0, unavailable=0, expectedMisses=count if miss else 0,
                                expectedTimeouts=count if control and not miss else 0, p50Ms=p50, p95Ms=p95))
        raw.append(dict(phase=phase, round=number, engine=engine, case=case, status=status,
                        deadlineMs=2000 if control else 5000, elapsedMs=p50 if number <= 28 else p95,
                        cpuMs=second))
    return dict(schema=1, host=host, rounds=30, raw=raw, summary=summary,
                workerStartupMs=dict(dom=1, chromium=2, blood=3))


class BudgetTests(unittest.TestCase):
    def test_reference_is_per_engine_case_and_percentile(self):
        actual = {key: (base, limit) for key, base, limit, _ in budgets.limits()}
        self.assertEqual(len(actual), 57 * 2)
        self.assertNotIn(("blood", "missing-selector", "p50"), actual)
        self.assertEqual(actual["dom", "static", "p50"], (Decimal("4.296"), Decimal("9.296")))
        self.assertEqual(actual["dom", "static", "p95"], (Decimal("14.199"), Decimal("24.199")))
        self.assertEqual(actual["chromium", "click", "p50"], (Decimal("360.377"), Decimal("396.4147")))
        self.assertEqual(actual["blood", "click", "p95"], (Decimal("316.701"), Decimal("380.0412")))

    def test_two_strict_exceedances_of_the_same_metric_are_required(self):
        boundary = {("dom", "static"): (Decimal("9.296"), Decimal("24.199"))}
        over = {("dom", "static"): (Decimal("9.297"), Decimal("24.200"))}
        self.assertEqual(budgets.compare(report(1, boundary), report(2, over)), [])
        first = {("dom", "static"): (12, 12), ("blood", "click"): (500, 500)}
        other = {("dom", "static"): (1, 40), ("chromium", "click"): (500, 500)}
        self.assertEqual(budgets.compare(report(1, first), report(2, other)), [])
        p50, p95 = budgets.compare(report(1, over), report(2, over))
        self.assertIn("WARNING dom/static p50", p50)
        self.assertIn("DIAGNOSTIC dom/static p95", p95)

    def test_incompatible_or_reused_runs_are_rejected(self):
        first = report(1)
        for other in (first, report(0), report(1, {("dom", "static"): (5, 5)})):
            with self.assertRaisesRegex(ValueError, "distinct runs"):
                budgets.compare(first, other)
        for field in ("os", "jvm", "revision", "resourcePolicy"):
            with self.subTest(field=field), self.assertRaises(ValueError):
                other = report(2)
                other["host"][field] = "changed"
                budgets.compare(first, other)
        other = report(2)
        other["host"]["engines"]["dom"]["sha256"] = "f" * 64
        with self.assertRaisesRegex(ValueError, "artifacts"):
            budgets.compare(first, other)

    def test_unchanged_but_unqualified_environment_is_rejected(self):
        first, second = report(1), report(2)
        for sample in (first, second):
            sample["host"]["engines"]["chromium"]["sha256"] = "b" * 64
        with self.assertRaisesRegex(ValueError, "Linux ARM64"):
            budgets.compare(first, second)

    def test_bad_report_cannot_hide_a_failure(self):
        for text in ('{"raw":[{"status":"timeout","status":"pass"}]}',
                     '{"cpuMs": Infinity}', '{"elapsedMs": NaN}'):
            with self.subTest(text=text), self.assertRaises(ValueError):
                budgets.read_report(io.StringIO(text))
        for value in ("2027-01-01Z", "2026-02-31T12:00:00Z", None):
            with self.subTest(value=value), self.assertRaises(ValueError):
                budgets.identify(dict(report(1)["host"], started=value))
        for changes in (dict(schema=True), dict(workerStartupMs=["dom", "chromium", "blood"])):
            with self.subTest(changes=changes), self.assertRaises(ValueError):
                budgets.observations(dict(report(1), **changes))
        for section, key, value in (("raw", "round", False), ("summary", "attempts", True),
                                    ("summary", "failures", False), ("summary", "p50Ms", True)):
            with self.subTest(section=section, key=key), self.assertRaises(ValueError):
                broken = report(1)
                broken[section][0][key] = value
                if key == "p50Ms":
                    broken["raw"][0]["elapsedMs"] = 1
                budgets.observations(broken)

    def test_first_render_warmup_and_negative_controls_still_matter(self):
        for index in (0, 3, 63, -1):
            with self.subTest(index=index), self.assertRaisesRegex(ValueError, "timeout"):
                broken = report(2)
                broken["raw"][index]["status"] = "timeout"
                budgets.observations(broken)
        broken = report(2)
        next(r for r in broken["raw"] if r["case"] == "missing-selector")["status"] = "pass"
        with self.assertRaisesRegex(ValueError, "expected-"):
            budgets.observations(broken)

    def test_partial_runs_or_inconsistent_summaries_do_not_count(self):
        for key in ("raw", "summary"):
            with self.subTest(key=key), self.assertRaises(ValueError):
                broken = report(2)
                broken[key].pop()
                budgets.observations(broken)
        broken = report(2)
        broken["summary"][-1]["p95Ms"] = 300
        with self.assertRaisesRegex(ValueError, "inconsistent p95"):
            budgets.observations(broken)

    def test_cli_warnings_are_advisory_but_failures_are_fatal(self):
        with tempfile.TemporaryDirectory() as directory:
            paths = [Path(directory) / f"{n}.json" for n in (1, 2)]
            for n, path in enumerate(paths, 1):
                sample = report(n, {("dom", "static"): (10, 25)})
                path.write_text(json.dumps(sample))
            command = [sys.executable, "-B", budgets.__file__, *paths]
            passed = subprocess.run(command, capture_output=True, text=True, check=True)
            self.assertIn("WARNING dom/static p50", passed.stdout)
            self.assertIn("DIAGNOSTIC dom/static p95", passed.stdout)
            sample["raw"][-1]["status"] = "unavailable"
            paths[-1].write_text(json.dumps(sample))
            failed = subprocess.run(command, capture_output=True, text=True)
            self.assertNotEqual(failed.returncode, 0)
            self.assertIn("unavailable", failed.stderr)
            self.assertNotIn("WARNING", failed.stdout)


if __name__ == "__main__":
    unittest.main()
