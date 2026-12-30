"""Mocha's transitive minimatch must stay patched when Kotlin regenerates its Yarn lock."""
from pathlib import Path
import re
import unittest


class PortableDependenciesTest(unittest.TestCase):
    def test_all_minimatch_resolutions_include_the_security_fix(self):
        lock = Path(__file__).resolve().parents[2] / "browser/dom/portable/kotlin-js-store/yarn.lock"
        versions = re.findall(r'^"?minimatch@.*:\n  version "([^"]+)"', lock.read_text(), re.MULTILINE)
        self.assertTrue(versions, "review the Yarn lock format or removal of minimatch")
        for version in versions:
            with self.subTest(version=version):
                self.assertGreaterEqual(tuple(map(int, version.split("."))), (11, 0, 25))
