"""Regression checks for the qualification harness without a native executable."""
from pathlib import Path
import json
import tempfile
import unittest
from unittest.mock import patch

import qualify


class QualificationTest(unittest.TestCase):
    def test_manifest_matches_supported_hosts(self):
        hosts = json.loads((Path(__file__).resolve().parents[1] / "release/hosts.json").read_text())
        release = {"NAME": "Ubuntu", "VERSION_ID": "24.04"}
        with patch("sys.platform", "linux"), patch("platform.machine", return_value="x86_64"), \
                patch("platform.freedesktop_os_release", return_value=release), \
                patch("platform.libc_ver", return_value=("glibc", "2.39")):
            self.assertEqual(qualify.host_name(), hosts["linuxX64"]["qualificationHost"])
        with patch("sys.platform", "darwin"), patch("platform.machine", return_value="arm64"), \
                patch("platform.mac_ver", return_value=("26.1", (), "arm64")):
            self.assertEqual(qualify.host_name(), hosts["macosArm64"]["qualificationHost"])

    def test_wrong_host_fails_before_launch(self):
        with patch.object(qualify, "host_name", return_value="other host"):
            with self.assertRaisesRegex(RuntimeError, "expected Ubuntu"):
                qualify.qualify(Path("unused"), 1000, "Ubuntu 24.04 x86_64 glibc")

    def test_new_staging_directory_detected_outside_page_directory(self):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            (root / "skrape-dom-abc123").mkdir()
            (root / "unrelated").mkdir()
            with patch.object(qualify, "Path", return_value=root):
                self.assertEqual(qualify.worker_directories(), {root / "skrape-dom-abc123"})
            with patch.object(qualify, "fault_cases"), patch.object(qualify, "exercise"), \
                    patch.object(qualify, "worker_directories", side_effect=[{"existing"}, {"existing", "new"}]):
                with self.assertRaisesRegex(RuntimeError, "worker directory"):
                    qualify.qualify(Path("unused"), 1000, None)


if __name__ == "__main__":
    unittest.main()
