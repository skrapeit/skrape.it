from pathlib import Path
import unittest
from unittest.mock import patch

import ci_scope


class ScopeTest(unittest.TestCase):
    def test_only_known_report_paths_skip_staging(self):
        docs = [Path(name) for name in (
            "docs/2.0/browser-support.md", "docs/roadmap/scale-and-output.md",
            "browser/dom/README.md", "browser/dom/reference.md", "browser/cdp/README.md",
            ".github/ISSUE_TEMPLATE/bug_report.md", "examples/README.md", "examples/published-kmp/README.md",
            "html-parser/README.md", "cli/release/README.md",
            "examples/browser-poc/browser-comparison.md", "examples/browser-poc/benchmark.md",
            "examples/browser-poc/browser-comparison.csv", "examples/browser-poc/browser-comparison-runs.csv",
        )]
        self.assertTrue(ci_scope.reports_only(docs))
        self.assertFalse(ci_scope.reports_only([]))
        for name in (
            "gradle/target-docs/README.md", "cli/release/QUICKSTART.md", "skills/skrape-cli/SKILL.md",
            "docs/2.0/quickstart/build.gradle.kts", ".github/workflows/build.yml",
            "examples/browser-poc/fixture.csv", "browser/src/Example.kt",
            "browser/dom/worker/WPT-LICENSE.md", "examples/browser-poc/src/test/resources/README.md",
        ):
            with self.subTest(name=name):
                self.assertFalse(ci_scope.reports_only(docs + [Path(name)]))

    @patch("ci_scope.subprocess.run")
    @patch("ci_scope.subprocess.check_output")
    def test_compare_to_exact_parent_and_keep_rename_sources(self, diff, parent):
        parent.return_value.returncode = 0
        parent.return_value.stdout = "base\n"
        self.assertFalse(ci_scope.changed_files("unrelated"))
        diff.assert_not_called()
        diff.return_value = b"src/code.kt\0docs/new\nname.md\0"
        files = ci_scope.changed_files("base")
        self.assertIn("--no-renames", diff.call_args.args[0])
        self.assertEqual(files, [Path("src/code.kt"), Path("docs/new\nname.md")])
        self.assertFalse(ci_scope.reports_only(files))
