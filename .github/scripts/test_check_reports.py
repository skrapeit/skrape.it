"""Small synthetic fixtures so these checks run before either report is merged."""
import csv
import os
import tempfile
import unittest
from itertools import product
from pathlib import Path
from unittest.mock import patch

import check_reports as reports


class ReportTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.addCleanup(os.chdir, Path.cwd())
        os.chdir(directory.name)

    def test_links(self):
        page = Path("notes.md")
        page.write_text("[link](a%20b.md#test-first)\n\n```\n[fake](absent)\n```\n[remote]: https://example.org")
        with self.assertRaisesRegex(ValueError, "missing target"):
            reports.check([page])
        target = Path("a b.md")
        target.write_text("# A different heading")
        with self.assertRaisesRegex(ValueError, "missing heading"):
            reports.check([page])
        target.write_text("# `Test` first!")
        reports.check([page])
        target.unlink()
        target.symlink_to("../outside.md")
        with self.assertRaises(ValueError):
            reports.check([page])

    @patch("check_reports.subprocess.check_output", return_value=b"unchanged.md\0")
    def test_incoming_links_survive_deletions(self, _tracked):
        Path("unchanged.md").write_text("[guide](deleted.md)")
        with self.assertRaisesRegex(ValueError, "missing target deleted.md"):
            reports.check_repository()

    @staticmethod
    def write(path, fields, rows):
        with path.open("w", newline="") as output:
            writer = csv.writer(output)
            writer.writerow(fields)
            writer.writerows(rows)

    def write_cases(self, series):
        reports.CASES_CSV.parent.mkdir(parents=True, exist_ok=True)
        self.fields = reports.case_fields(series)
        self.cases = []
        size = len(series)
        for engine, case in product(reports.ENGINES, reports.CASES):
            control = "expected-missing" if engine == "dom" else "expected-timeout"
            self.cases.append([engine, case, control if case == "missing-selector" else "pass", 30]
                              + [30] * size + [1] * (size - 1) + [2, 100] + [4] * size + [0]
                              + [0] * (size * 2) + [1] * (size * 3))
        self.write(reports.CASES_CSV, self.fields, self.cases)

    def test_original_table(self):
        self.write_cases(["ready", "repeatA", "repeatB"])
        self.assertEqual(len(self.cases), 60)
        self.assertEqual(self.fields, """
            engine case expected trialsPerSeries readyPassed repeatAPassed repeatBPassed
            readyP50Ms repeatAP50Ms repeatBP50Ms p50SpreadPct readyP95Ms repeatAP95Ms repeatBP95Ms p95SpreadPct
            readyTimeouts repeatATimeouts repeatBTimeouts readyUnavailable repeatAUnavailable repeatBUnavailable
            readyMedianCpuMs repeatAMedianCpuMs repeatBMedianCpuMs readyPeakRssKiB repeatAPeakRssKiB repeatBPeakRssKiB
            readyPeakThreads repeatAPeakThreads repeatBPeakThreads
        """.split())
        reports.check([reports.CASES_CSV])
        for column, value, error in [
            ("p50SpreadPct", 99, "spread"),
            ("readyPassed", 29, "outcome"),
            ("repeatAP95Ms", "NaN", "percentiles"),
            ("expected", "expected-missing", "control"),
        ]:
            with self.subTest(column=column):
                rows = [self.cases[0].copy()] + self.cases[1:]
                rows[0][self.fields.index(column)] = value
                self.write(reports.CASES_CSV, self.fields, rows)
                with self.assertRaisesRegex(ValueError, error):
                    reports.check([reports.CASES_CSV])

    def write_tables(self, series):
        self.write_cases(series)
        rows = []
        for (i, run), engine in product(enumerate(series), reports.ENGINES):
            timeouts = 0 if engine == "dom" else 30
            rows.append([run, engine, 1, 2, "pass", 20, 0, 600, 0, timeouts, 30 - timeouts, 0, 0,
                         390, 390, 1, 2, 12, 4, f"2026-12-29T12:00:{i:02d}Z", f"{i:064x}"])
        self.write(reports.RUNS_CSV, reports.RUN_FIELDS, rows)
        return rows

    def test_extended_tables(self):
        rows = self.write_tables(["ready", "repeatA", "repeatB", "repeatC", "repeatD"])
        reports.check([reports.RUNS_CSV])
        for invalid, error in [(rows[1:], "missing rows"), (rows * 2, "duplicate")]:
            self.write(reports.RUNS_CSV, reports.RUN_FIELDS, invalid)
            with self.assertRaisesRegex(ValueError, error):
                reports.check([reports.CASES_CSV])
        rows[0][reports.RUN_FIELDS.index("expectedMisses")] = 0
        self.write(reports.RUNS_CSV, reports.RUN_FIELDS, rows)
        with self.assertRaisesRegex(ValueError, "expectedMisses"):
            reports.check([reports.RUNS_CSV])
        rows[0][reports.RUN_FIELDS.index("expectedMisses")] = 30
        rows[0][-1] = "f" * 64
        self.write(reports.RUNS_CSV, reports.RUN_FIELDS, rows)
        with self.assertRaisesRegex(ValueError, "identity"):
            reports.check([reports.RUNS_CSV])

    def test_additional_repeats_must_match_both_tables(self):
        rows = self.write_tables(["ready", "repeatA", "repeatB", "repeatC", "repeatD", "repeatE", "repeatF"])
        reports.check([reports.CASES_CSV, reports.RUNS_CSV])
        self.write(reports.RUNS_CSV, reports.RUN_FIELDS, rows[:-3])
        with self.assertRaisesRegex(ValueError, "missing rows"):
            reports.check([reports.RUNS_CSV])
        for row in rows[-3:]:
            row[-1] = rows[0][-1]
        self.write(reports.RUNS_CSV, reports.RUN_FIELDS, rows)
        with self.assertRaisesRegex(ValueError, "reused report"):
            reports.check([reports.RUNS_CSV])

    def test_newest_repeat_is_checked_for_failures(self):
        self.write_tables(["ready", "repeatA", "repeatB", "repeatC", "repeatD", "repeatE"])
        self.cases[0][self.fields.index("repeatEPassed")] = 29
        self.write(reports.CASES_CSV, self.fields, self.cases)
        with self.assertRaisesRegex(ValueError, "unexpected outcome in repeatE"):
            reports.check([reports.CASES_CSV])

    def test_missing_repeat_is_invalid_even_when_both_tables_agree(self):
        self.write_tables(["ready", "repeatA", "repeatB", "repeatC", "repeatD", "repeatF"])
        with self.assertRaisesRegex(ValueError, "unknown or duplicate row"):
            reports.check([reports.RUNS_CSV])

    def test_run_table_requires_at_least_the_first_five_series(self):
        self.write_tables(["ready", "repeatA", "repeatB", "repeatC"])
        with self.assertRaisesRegex(ValueError, "unexpected series count"):
            reports.check([reports.CASES_CSV])

    def test_single_letter_repeat_names_end_at_z(self):
        series = ["ready"] + ["repeat" + letter for letter in "ABCDEFGHIJKLMNOPQRSTUVWXYZ"]
        self.write_tables(series)
        reports.check([reports.CASES_CSV])
        self.write_tables(series + ["repeatAA"])
        with self.assertRaisesRegex(ValueError, "unexpected series count"):
            reports.check([reports.CASES_CSV])


if __name__ == "__main__":
    unittest.main()
