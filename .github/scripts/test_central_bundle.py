"""Offline release checks. No Central credentials, keyserver or publisher calls."""
import hashlib
from io import BytesIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import central_bundle as central


VERSION = "2.0.0-rc.3"
DEPLOYMENT = "a1922081-77e2-4111-b2da-fd7ae5ce14ba"


def status(state, deployment=DEPLOYMENT):
    return json.dumps({"deploymentId": deployment, "deploymentState": state}).encode()


class CentralBundleTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.work = Path(temp.name)
        self.repo = self.work / "local"
        self.artifact = f"it/skrape/skrapeit-iosarm64/{VERSION}/skrapeit-iosarm64-{VERSION}.klib"
        self.payload = self.repo / self.artifact
        self.payload.parent.mkdir(parents=True)
        self.payload.write_bytes(b"klib")
        self.signature = self.repo / (self.artifact + ".asc")
        self.signature.write_bytes(b"detached")
        (self.payload.parents[1] / "maven-metadata-local.xml").write_text("local")
        self.manifest = {
            file.relative_to(self.repo).as_posix(): hashlib.sha256(file.read_bytes()).hexdigest()
            for file in (self.payload, self.signature)
        }

    def pack(self):
        return central.pack(self.repo, VERSION, self.manifest)

    def test_exact_signed_files_and_generated_checksums_only(self):
        bundle = self.pack()
        verification = self.work / "signatures"
        self.assertEqual(central.verify(bundle, self.manifest, verification), 4)
        with ZipFile(BytesIO(bundle)) as archive:
            expected = [self.artifact + suffix for suffix in ("", ".asc", ".md5", ".sha1")]
            self.assertCountEqual(archive.namelist(), expected)
            for name in self.manifest:
                self.assertEqual(archive.read(name), (self.repo / name).read_bytes())
                self.assertEqual((verification / name).read_bytes(), archive.read(name))
            for algorithm in ("md5", "sha1"):
                digest = hashlib.new(algorithm, b"klib", usedforsecurity=False).hexdigest()
                self.assertEqual(archive.read(self.artifact + "." + algorithm), digest.encode())

    def test_supplied_checksums_stay_forbidden_even_when_signed_and_in_manifest(self):
        for suffix in (".sha256", ".sha512"):
            for name in (self.artifact + suffix, self.artifact + suffix + ".asc"):
                (self.repo / name).write_bytes(b"unexpected")
                self.manifest[name] = hashlib.sha256(b"unexpected").hexdigest()
            with self.subTest(suffix=suffix), self.assertRaisesRegex(ValueError, "supplied checksum"):
                self.pack()
            for name in (self.artifact + suffix, self.artifact + suffix + ".asc"):
                (self.repo / name).unlink()
                del self.manifest[name]

    @patch.object(central, "request")
    @patch.object(central.subprocess, "run")
    def test_prepare_counts_identical_files_at_distinct_coordinates_and_never_uploads(self, check, request):
        manifest = self.work / "manifest.json"
        report = self.work / "summary"
        bundle = self.work / "central.zip"
        for name, digest in list(self.manifest.items()):
            other = name.replace("iosarm64", "iossimulatorarm64")
            (self.repo / other).parent.mkdir(parents=True, exist_ok=True)
            (self.repo / other).write_bytes((self.repo / name).read_bytes())
            self.manifest[other] = digest
        manifest.write_text(json.dumps(self.manifest))
        env = {"RELEASE_VERSION": VERSION, "GITHUB_STEP_SUMMARY": str(report)}
        args = ["central_bundle.py", "prepare", str(self.repo), str(manifest), str(bundle)]
        with patch.dict(central.os.environ, env, clear=True), patch("sys.argv", args):
            central.main()
        check.assert_called_once()
        request.assert_not_called()
        self.assertIn("8 files (2 payloads, 2 signatures, 4 checksums)", report.read_text())
        with ZipFile(bundle) as archive:
            self.assertEqual(len(archive.namelist()), 8)
            for name in self.manifest:
                self.assertEqual(archive.read(name), (self.repo / name).read_bytes())

    def test_missing_or_changed_artifacts_and_signatures_fail(self):
        for file in (self.payload, self.signature):
            with self.subTest(file=file.name):
                original = file.read_bytes()
                file.unlink()
                with self.assertRaises(ValueError):
                    self.pack()
                file.write_bytes(original + b"changed")
                with self.assertRaises(ValueError):
                    self.pack()
                file.write_bytes(original)

    def test_reject_unexpected_files_including_prebuilt_checksums_and_other_versions(self):
        for name in ("extra.jar", "extra.jar.asc", ".hidden", self.payload.name + ".sha1", "../older/other.pom"):
            file = self.payload.parent / name
            file.parent.mkdir(exist_ok=True)
            file.write_bytes(b"unexpected")
            with self.subTest(name=name), self.assertRaises(ValueError):
                self.pack()
            file.unlink()

    def test_even_manifest_entries_must_be_visible_to_the_signature_check(self):
        for path in (self.payload, self.signature):
            hidden = path.rename(path.with_name("." + path.name))
            self.manifest[hidden.relative_to(self.repo).as_posix()] = self.manifest.pop(path.relative_to(self.repo).as_posix())
        with self.assertRaisesRegex(ValueError, "Unexpected staging entry"):
            self.pack()

    def test_manifest_cannot_omit_a_signature_or_use_another_version(self):
        with self.assertRaises(ValueError):
            central.pack(self.repo, "2.0.0", self.manifest)
        self.signature.unlink()
        del self.manifest[self.artifact + ".asc"]
        with self.assertRaises(ValueError):
            self.pack()

    def test_zip_content_is_checked_independently_of_staging(self):
        for entry in ("", ".asc", ".md5", ".sha1", ".sha256", ".sha512", ".extra"):
            modified = BytesIO()
            with ZipFile(BytesIO(self.pack())) as original, ZipFile(modified, "w") as archive:
                for name in original.namelist():
                    if name != self.artifact + entry:
                        archive.writestr(name, original.read(name))
                archive.writestr(self.artifact + entry, b"changed")
            with self.subTest(entry=entry), self.assertRaises(ValueError):
                central.verify(modified.getvalue(), self.manifest, self.work / "verification")

    @patch.object(central, "request")
    def test_changed_bundle_never_reaches_the_portal(self, request):
        bundle = self.pack()
        with self.assertRaises(ValueError):
            central.publish(bundle + b"changed", hashlib.sha256(bundle).hexdigest())
        request.assert_not_called()

    @patch.object(central.time, "sleep")
    @patch.object(central, "request")
    def test_uploads_exact_bytes_once_and_waits_for_publication(self, request, sleep):
        bundle = self.pack()
        request.side_effect = [DEPLOYMENT.encode(), status("VALIDATING"), status("PUBLISHING"), status("PUBLISHED")]
        central.publish(bundle, hashlib.sha256(bundle).hexdigest())
        submit, *polls = request.call_args_list
        path, body, content_type = submit.args
        self.assertEqual(path, "/upload?publishingType=AUTOMATIC")
        boundary = content_type.split("boundary=")[1].encode()
        self.assertEqual(body.split(b"\r\n\r\n", 1)[1], bundle + b"\r\n--" + boundary + b"--\r\n")
        self.assertEqual([call.args[0] for call in polls], [f"/status?id={DEPLOYMENT}"] * 3)
        self.assertEqual(sleep.call_count, 2)

    @patch.object(central, "request")
    def test_failed_or_unrelated_deployment_stops_the_release(self, request):
        bundle = self.pack()
        for result in (status("FAILED"), status("PUBLISHED", "other")):
            request.side_effect = [DEPLOYMENT.encode(), result]
            with self.assertRaises(RuntimeError):
                central.publish(bundle, hashlib.sha256(bundle).hexdigest())
