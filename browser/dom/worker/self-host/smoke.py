"""Black-box checks on a copy of the one file, outside the build tree."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


class SelfHostTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="skrape single file ")
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.exe = self.root / "renamed skrape"
        shutil.copyfile(BINARY, self.exe)
        self.exe.chmod(0o555)

    def invoke(self, *args, status=0, via=None):
        with subprocess.Popen(
            [via or self.exe, *args],
            cwd="/",
            env={"LANG": "C", "TZ": "UTC", "PATH": "/nonexistent", "TMPDIR": str(self.root)},
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
        ) as process:
            try:
                out, err = process.communicate(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.communicate()
                raise
            self.assertEqual(process.returncode, status, (out, err))
            if status:
                self.assertEqual(out, "")
                return err
            self.assertEqual(err, "")
            result = json.loads(out)
            worker = result.pop("worker")
            self.assertGreater(worker, 0)
            self.assertNotEqual(worker, process.pid)
            with self.assertRaises(ProcessLookupError):
                os.kill(worker, 0)
            self.assertEqual(result, dict(
                host=process.pid, zip=args[1] if len(args) > 1 else "10115",
                clicks=2, requests=2, totalMinor=50190,
            ))

    def test_only_one_executable_and_fresh_state(self):
        self.invoke("demo")
        self.invoke("demo", "01067")
        self.assertEqual(list(self.root.iterdir()), [self.exe])

    def test_symlink_and_unrelated_working_directory(self):
        link = self.root / "shortcut"
        link.symlink_to(self.exe.name)
        self.invoke("demo", "20095", via=link)

    def test_missing_postcondition_rejects_stale_price(self):
        error = self.invoke("missing", status=1)
        self.assertIn("worker rejected action", error)

    def test_invalid_input_is_rejected(self):
        for args in [(), ("demo", "12'34"), ("demo", "01067", "extra")]:
            self.assertIn("usage:", self.invoke(*args, status=2))

    def test_direct_worker_invocation_is_refused(self):
        self.invoke("--dom-worker", status=71)


if __name__ == "__main__":
    BINARY = Path(sys.argv.pop(1)).resolve(strict=True)
    unittest.main(verbosity=2)
