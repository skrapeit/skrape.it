"""Build the Central bundle once. Only the publish command contacts the Portal."""
import argparse
import base64
import hashlib
from http.client import HTTPSConnection
from io import BytesIO
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
from tempfile import TemporaryDirectory
import time
from uuid import UUID
from zipfile import ZipFile, ZIP_DEFLATED

# Only these sidecars are required by https://central.sonatype.org/publish/requirements/
REQUIRED_CHECKSUMS = ("md5", "sha1")
CHECKSUM_SUFFIXES = (".md5", ".sha1", ".sha256", ".sha512")
API = "/api/v1/publisher"


def inventory(repository, version, manifest):
    if not manifest or not re.fullmatch(r"\d+\.\d+\.\d+(?:-[\w.-]+)?", version) or version.endswith("-SNAPSHOT"):
        raise ValueError("Expected a non-empty release manifest and a release version")
    found = set()
    for path in repository.rglob("*"):
        name = path.relative_to(repository).as_posix()
        if path.is_symlink():
            raise ValueError(f"Unexpected symlink {name}")
        if path.is_dir():
            continue
        if re.fullmatch(r"it/skrape/skrapeit[\w.-]*/maven-metadata-local\.xml", name):
            continue
        if not path.is_file() or not re.fullmatch(r"it/skrape/skrapeit[\w.-]*/" + re.escape(version) + r"/[\w-][\w.-]*", name):
            raise ValueError(f"Unexpected staging entry {name}")
        found.add(name)
    if found != manifest.keys():
        raise ValueError(f"Staging differs from verified publication: {sorted(found ^ manifest.keys())[:5]}")
    for name in found:
        if name.endswith(".asc"):
            if name[:-4] not in found or name[:-4].endswith(".asc"):
                raise ValueError(f"Orphan signature {name}")
        elif name + ".asc" not in found or name.endswith(CHECKSUM_SUFFIXES):
            raise ValueError(f"Unsigned payload or supplied checksum {name}")


def checksums(name, content):
    # Central requires legacy digests for compatibility. Signatures protect the payload.
    if not name.endswith(".asc"):
        for algorithm in REQUIRED_CHECKSUMS:
            digest = hashlib.new(algorithm, content, usedforsecurity=False).hexdigest()
            yield f"{name}.{algorithm}", digest.encode("ascii")


def pack(repository, version, manifest):
    inventory(repository, version, manifest)
    output = BytesIO()
    with ZipFile(output, "w", ZIP_DEFLATED) as archive:
        for name in sorted(manifest):
            data = (repository / name).read_bytes()
            if not data or hashlib.sha256(data).hexdigest() != manifest[name]:
                raise ValueError(f"Changed release file {name}")
            archive.writestr(name, data)
            for path, digest in checksums(name, data):
                archive.writestr(path, digest)
    return output.getvalue()


def verify(bundle, manifest, directory):
    # Only signed payloads and their detached signatures go to the existing GnuPG check.
    with ZipFile(BytesIO(bundle)) as archive:
        expected = set(manifest)
        for name, digest in manifest.items():
            data = archive.read(name)
            if hashlib.sha256(data).hexdigest() != digest:
                raise ValueError(f"Archive differs from staging: {name}")
            for path, checksum in checksums(name, data):
                expected.add(path)
                if archive.read(path) != checksum:
                    raise ValueError(f"Wrong checksum {path}")
            target = directory / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
        if sorted(archive.namelist()) != sorted(expected):
            raise ValueError("Unexpected or duplicate entry in Central bundle")
        return len(expected)


def request(endpoint, body=b"", content_type="application/json"):
    user = os.environ["CENTRAL_USERNAME"]
    password = os.environ["CENTRAL_PASSWORD"]
    token = base64.b64encode(f"{user}:{password}".encode()).decode()
    connection = HTTPSConnection("central.sonatype.com", timeout=300)
    try:
        connection.request("POST", API + endpoint, body, {
            "Authorization": "Bearer " + token,
            "Content-Type": content_type,
        })
        response = connection.getresponse()
        if not 200 <= response.status < 300:
            raise RuntimeError(f"Central returned HTTP {response.status}")
        return response.read()
    finally:
        connection.close()


def publish(bundle, expected_digest):
    if hashlib.sha256(bundle).hexdigest() != expected_digest:
        raise ValueError("Central bundle changed after verification")
    boundary = secrets.token_hex(24)
    prefix = (f'--{boundary}\r\nContent-Disposition: form-data; name="bundle"; filename="central.zip"\r\n'
              'Content-Type: application/zip\r\n\r\n').encode()
    body = prefix + bundle + f"\r\n--{boundary}--\r\n".encode()
    # Never retry a submission. A timeout may already have created a deployment.
    deployment = UUID(request("/upload?publishingType=AUTOMATIC", body,
                              f"multipart/form-data; boundary={boundary}").decode().strip())
    print(f"Central deployment {deployment}", flush=True)
    for _ in range(120):
        status = json.loads(request(f"/status?id={deployment}"))
        if status["deploymentId"] != str(deployment):
            raise RuntimeError("Unexpected deployment ID")
        state = status["deploymentState"]
        if state == "PUBLISHED":
            print(f"Published {deployment}")
            return
        if state not in {"PENDING", "VALIDATING", "VALIDATED", "PUBLISHING"}:
            raise RuntimeError(f"Check Central deployment {deployment}: {state}")
        time.sleep(10)
    raise TimeoutError(f"Check Central deployment {deployment} before retrying")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    prepare = commands.add_parser("prepare")
    prepare.add_argument("repository", type=Path)
    prepare.add_argument("manifest", type=Path)
    prepare.add_argument("archive", type=Path)
    prepare.add_argument("--public-key", type=Path, help="Local public key for an offline rehearsal")
    upload = commands.add_parser("publish")
    upload.add_argument("archive", type=Path)
    args = parser.parse_args()
    if args.command == "publish":
        publish(args.archive.read_bytes(), os.environ["VERIFIED_SHA256"])
        return

    manifest = json.loads(args.manifest.read_text())
    bundle = pack(args.repository, os.environ["RELEASE_VERSION"], manifest)
    with TemporaryDirectory() as work:
        entries = verify(bundle, manifest, Path(work))
        command = ["bash", Path(__file__).with_name("verify-signatures.sh"), work]
        if args.public_key:
            command.append(args.public_key)
        subprocess.run(command, check=True)
    digest = hashlib.sha256(bundle).hexdigest()
    with args.archive.open("xb") as output:
        output.write(bundle)
    payloads = sum(not name.endswith(".asc") for name in manifest)
    summary = (f"Central ZIP contains {entries} files "
               f"({payloads} payloads, {len(manifest) - payloads} signatures, {entries - len(manifest)} checksums).")
    print(summary)
    if "GITHUB_STEP_SUMMARY" in os.environ:
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as report:
            print(summary, file=report)
    print(f"Verified Central bundle SHA-256 {digest}")
    if "GITHUB_OUTPUT" in os.environ:
        with open(os.environ["GITHUB_OUTPUT"], "a") as output:
            print(f"sha256={digest}", file=output)


if __name__ == "__main__":
    main()
