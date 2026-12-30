"""Exercise package invariants without signing credentials or a platform build."""

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import package


class PackageTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        identity = self.root / "generated/buildInfo/identity.txt"
        identity.parent.mkdir(parents=True)
        identity.write_text("0.2.0\n" + "1" * 64 + "\n")
        self.files = {"skrape": b"public", "sbom.cdx.json": b"{}", "shops/job.json": b"{}"}
        self.assets = self.root / "assets"
        self.base = self.assets / "skrape-cli-v0.2.0-linux-x64"
        self.args = ["package.py", "linuxX64", "cli-v0.2.0", "a" * 40, str(self.assets), "--combined"]

    def invoke(self, *args):
        with patch.object(package, "APP", self.root), patch("sys.argv", self.args + list(args)), \
                patch.object(package, "payload", return_value=(self.files, "2" * 64)):
            package.main()

    def test_candidate_pins_executable_worker_parser_and_inventory(self):
        self.invoke()
        self.invoke("--verify", str(self.root / "unpacked"))
        self.assertEqual((self.root / "unpacked/skrape").read_bytes(), self.files["skrape"])
        manifest = json.loads(Path(str(self.base) + ".json").read_bytes())
        self.assertEqual(manifest["parserSha256"], "1" * 64)
        self.assertEqual(manifest["workerSha256"], "2" * 64)
        self.assertEqual(manifest["executableSha256"], package.digest(self.files["skrape"]))
        self.assertEqual(manifest["sbomSha256"], package.digest(self.files["sbom.cdx.json"]))
        self.assertTrue(manifest["download"].endswith("/cli-v0.2.0/" + self.base.name + ".tar.gz"))

    def test_refuse_version_mismatch_before_packaging(self):
        self.args[2] = "cli-v0.3.0"
        with patch("sys.stderr"), self.assertRaises(SystemExit):
            self.invoke()
        self.assertFalse(self.assets.exists())

    def test_examples_ignore_extra_files_and_reject_links(self):
        examples = package.shop_examples(Path("cli/examples/four-shops/fixtures"))
        for name, content in examples.items():
            (self.root / Path(name).name).write_bytes(content)
        private = self.root / "private.json"
        private.write_text("not for distribution")
        self.assertEqual(package.shop_examples(self.root), examples)
        (self.root / "a.html").unlink()
        (self.root / "a.html").symlink_to(private)
        with self.assertRaisesRegex(ValueError, "regular shop fixture"):
            package.shop_examples(self.root)

    def test_local_build_requires_development_version_and_has_no_download(self):
        self.args[3] = "local"
        with patch("sys.stderr"), self.assertRaises(SystemExit):
            self.invoke()
        self.args[2] = "cli-v0.3.0-dev"
        (self.root / "generated/buildInfo/identity.txt").write_text("0.3.0-dev\n" + "1" * 64 + "\n")
        self.invoke()
        manifest = self.assets / "skrape-cli-v0.3.0-dev-linux-x64.json"
        self.assertIsNone(json.loads(manifest.read_text())["download"])

    def test_refuse_changed_downloads_before_unpacking(self):
        self.invoke()
        for suffix in (".tar.gz", ".cdx.json", ".sha256", ".json"):
            path = Path(str(self.base) + suffix)
            original = path.read_bytes()
            path.write_bytes(original + b"changed")
            destination = self.root / "unpacked"
            with self.subTest(suffix=suffix), self.assertRaises(ValueError):
                self.invoke("--verify", str(destination))
            self.assertFalse(destination.exists())
            path.write_bytes(original)

    def test_only_exact_package_members_are_extracted(self):
        for index, files in enumerate(({"skrape": b"public"}, {**self.files, "extra": b"x"},
                                       {**self.files, "skrape": b"forged"})):
            archive = self.root / f"case-{index}.tar.gz"
            destination = self.root / f"case-{index}"
            package.pack(archive, files)
            with self.subTest(index=index), self.assertRaises(ValueError):
                package.verify(archive, self.files, destination)
            self.assertFalse((destination / "skrape").exists())


if __name__ == "__main__":
    unittest.main()
