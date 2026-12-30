"""Assemble and verify a local CLI candidate. Authenticate the manifest separately."""

import argparse
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import re
import tarfile


HOSTS = {
    "macosArm64": ("macos-arm64", "macOS 26 on Apple Silicon"),
    "linuxX64": ("linux-x64", "Ubuntu 24.04 x86-64 glibc"),
}
REPO = "https://github.com/skrapeit/skrape.it"
APP = Path("cli/app/build")
NOTICES = {
    "LICENSE": Path("LICENSE"),
    "CLI-NOTICES.txt": Path("cli/CLI-NOTICES.txt"),
    "SKILL.md": Path("skills/skrape-cli/SKILL.md"),
    "README.md": Path("cli/release/QUICKSTART.md"),
    "page.html": Path("cli/contracts/v1/examples/a.html"),
}


def encode(record):
    return (json.dumps(record, sort_keys=True, indent=2) + "\n").encode()


def digest(data):
    return sha256(data).hexdigest()


def inventory(target, version, commit, worker):
    modules = (APP / "components" / f"{target}.txt").read_text().splitlines()
    components = []
    for line in modules:
        group, name, resolved = line.split(":")
        components.append({"type": "library", "group": group, "name": name, "version": resolved})
    required = ["clikt-core", "okio", "kotlinx-serialization-core", "kotlinx-serialization-json"]
    if worker:
        required += ["skrapeit-html-parser", "skrapeit-dsl", "skrapeit-browser-dom",
                     "skrapeit-fetcher-async", "ktor-client-curl"]
        components.append({"type": "application", "name": "skrape-worker", "version": commit,
                           "hashes": [{"alg": "SHA-256", "content": worker}]})
    for expected in required:
        if not any(item["name"] == expected + "-" + target.lower() for item in components):
            raise ValueError(f"missing resolved component {expected}")
    native = Path((APP / "konan.txt").read_text().strip())
    kotlin = native.name.rsplit("-", 1)[-1]
    components.append({"type": "library", "name": "Kotlin/Native", "version": kotlin})
    source_modules = ["skrape-cli-engine"]
    if not worker:
        source_modules += ["skrapeit-html-parser", "skrapeit-dsl"]
    for name in source_modules:
        components.append({"type": "library", "name": name, "version": commit})
    return encode({
        "bomFormat": "CycloneDX", "specVersion": "1.6", "version": 1,
        "metadata": {"component": {"type": "application", "name": "skrape", "version": version}},
        "components": components,
    })


def shop_examples(directory):
    files = {}
    for name in ("job.json", "a.html", "a.json", "b-raw.html", "b-rendered.html", "b.json",
                 "c.html", "c.json", "d.html", "d-corrected.html", "d.json"):
        path = directory / name
        if path.is_symlink() or not path.is_file():
            raise ValueError(f"expected regular shop fixture {name}")
        files["shops/" + name] = path.read_bytes()
    return files


def combined_files(target, contents):
    dom = Path("cli/dom")
    worker = Path("cli/build/dom/payload") / target
    for name in ("shop-b.html", "shop-b.json", "shop-b-recipe.json", "two_sessions.py"):
        contents[name] = (dom / name).read_bytes()
    contents.update(shop_examples(Path("cli/examples/four-shops/fixtures")))
    for name in ("NATIVE-NOTICES.txt", "THIRD-PARTY-NOTICES.txt", "POLYWASM-LICENSE", "QUICKJS-LICENSE"):
        contents["notices/" + name] = (worker / name).read_bytes()
    support = Path("build/native-contracts/support")
    for name in ("native.sb", "lockdown.c", "THIRD-PARTY-NOTICES.txt"):
        contents[name] = (support / name).read_bytes()
    contents["README.md"] = (dom / "SINGLE.md").read_bytes()
    contents["CLI-NOTICES.txt"] += (dom / "NOTICES.txt").read_bytes()
    contents["skrape"] = (Path("cli/build/linked") / target / "skrape-embedded-public.kexe").read_bytes()
    return digest((worker / "skrape-worker").read_bytes())


def payload(target, version, commit, combined):
    contents = {name: path.read_bytes() for name, path in NOTICES.items()}
    licenses = Path((APP / "konan.txt").read_text().strip()) / "licenses"
    for path in licenses.rglob("*"):
        if path.is_file():
            contents["kotlin-native-licenses/" + path.relative_to(licenses).as_posix()] = path.read_bytes()
    if not contents.get("kotlin-native-licenses/LICENSE.txt"):
        raise ValueError("missing Kotlin license")
    recipes = re.findall(r"```json\n(.*?)\n```", contents["SKILL.md"].decode(), re.S)
    for name, text in zip(["offer.json", "job.json"], recipes, strict=True):
        contents[name] = encode(json.loads(text))
    worker = None
    if combined:
        worker = combined_files(target, contents)
    else:
        notices = Path("html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser")
        contents["THIRD-PARTY-NOTICES.txt"] = (notices / "THIRD-PARTY-NOTICES.txt").read_bytes()
        contents["skrape"] = (APP / "bin" / target / "releaseExecutable/skrape.kexe").read_bytes()
    contents["sbom.cdx.json"] = inventory(target, version, commit, worker)
    return contents, worker


def mode(name):
    return 0o755 if name == "skrape" else 0o644


def pack(archive, files):
    with tarfile.open(archive, "x:gz") as output:
        for name, data in sorted(files.items()):
            entry = tarfile.TarInfo(name)
            entry.mode = mode(name)
            entry.size = len(data)
            output.addfile(entry, BytesIO(data))


def verify(archive, files, destination):
    destination.mkdir(mode=0o700)
    verified = {}
    with tarfile.open(archive, "r:gz") as stream:
        pending = set(files)
        for entry in stream:
            name = entry.name
            if (not entry.isfile() or name not in pending or entry.size != len(files[name])
                    or entry.mode != mode(name)):
                raise ValueError("unexpected archive member")
            pending.remove(name)
            verified[name] = stream.extractfile(entry).read()
            if verified[name] != files[name]:
                raise ValueError("archive differs from built payload")
        if pending:
            raise ValueError("incomplete archive")
    for name, data in verified.items():
        path = destination / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
        path.chmod(mode(name))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=HOSTS)
    parser.add_argument("tag")
    parser.add_argument("commit")
    parser.add_argument("directory", type=Path)
    parser.add_argument("--combined", action="store_true", help="Package the embedded public HTTP and DOM build")
    parser.add_argument("--verify", type=Path, help="verify then unpack to a new directory")
    args = parser.parse_args()
    development = args.combined and args.commit == "local"
    pattern = r"cli-v(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}" + ("-dev" if development else "")
    if (len(args.tag) > 69 or not re.fullmatch(pattern, args.tag)
            or not development and not re.fullmatch("[0-9a-f]{40}", args.commit)):
        parser.error("expected cli-vX.Y.Z and full source commit")
    version = args.tag.removeprefix("cli-v")
    platform, minimum = HOSTS[args.target]
    base = f"skrape-{args.tag}-{platform}"
    built, identity = (APP / "generated/buildInfo/identity.txt").read_text().splitlines()
    if built != version or not re.fullmatch("[0-9a-f]{64}", identity):
        parser.error("unexpected build version or parser identity")
    files, worker = payload(args.target, version, args.commit, args.combined)
    archive = args.directory / (base + ".tar.gz")
    if args.verify is None:
        args.directory.mkdir(parents=True, exist_ok=True)
        pack(archive, files)
    data = archive.read_bytes()
    manifest = encode({
        "manifestVersion": 1, "tag": args.tag, "version": version, "source": args.commit,
        "repository": REPO, "platform": platform, "qualificationHost": minimum,
        "parserSha256": identity,
        "download": None if development else f"{REPO}/releases/download/{args.tag}/{archive.name}",
        "bytes": len(data), "sha256": digest(data), "executableSha256": digest(files["skrape"]),
        "contracts": {"recipe": 1, "job": 1, "result": 1, "savedRun": 1}, "engines": ["html", "http", "dom"] if worker else ["html"],
        "workerSha256": worker,
        "sbomSha256": digest(files["sbom.cdx.json"]),
    })
    sidecars = {
        f"{base}.json": manifest,
        f"{base}.sha256": f"{digest(data)}  {archive.name}\n".encode(),
        f"{base}.cdx.json": files["sbom.cdx.json"],
    }
    for name, expected in sidecars.items():
        path = args.directory / name
        if args.verify is None:
            path.write_bytes(expected)
        elif path.read_bytes() != expected:
            raise ValueError("manifest, checksum or SBOM mismatch")
    if args.verify is not None:
        verify(archive, files, args.verify)


if __name__ == "__main__":
    main()
