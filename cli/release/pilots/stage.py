"""Stage local experiments from the two verified combined archives. No publishing or installs."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tarfile
import zipfile

HERE = Path(__file__).resolve().parent
VERSION = "0.2.0-dev"
TARGETS = {"macosArm64": ("darwin", "arm64"), "linuxX64": ("linux", "x64")}


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def write_json(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n")


def verify(archive, expected, key):
    if digest(archive) != expected:
        raise ValueError("archive does not match the approved digest")
    subprocess.run(["openssl", "dgst", "-sha256", "-verify", key, "-signature",
                    str(archive) + ".sig", archive], check=True)


def unpack(archive, directory):
    with tarfile.open(archive, "r:gz") as package:
        members = package.getmembers()
        if any(not (m.isfile() or m.isdir()) for m in members) or sum(m.size for m in members) > 96 * 1024**2:
            raise ValueError("unexpected archive contents")
        package.extractall(directory, members=members, filter="data")
    binary = directory / "skrape"
    if not binary.is_file() or not binary.stat().st_mode & 0o111:
        raise ValueError("missing executable")
    for required in ("LICENSE", "CLI-NOTICES.txt", "SKILL.md", "shop-b.html", "shop-b.json", "shop-b-recipe.json"):
        if not (directory / required).is_file():
            raise ValueError("missing package file")
    return digest(binary)


def bundle(folder, os_name, arch, path):
    # A fixture-only MCP server. No user paths, network or background service.
    manifest = {
        "manifest_version": "0.3", "name": f"skrape-demo-{os_name}-{arch}", "version": VERSION,
        "description": "Inspect the bundled demonstration shop over local stdio.",
        "author": {"name": "skrape{it}"}, "compatibility": {"platforms": [os_name]},
        "server": {"type": "binary", "entry_point": "server/skrape", "mcp_config": {
            "command": "${__dirname}/server/skrape", "args": [
                "session", "${__dirname}/server/shop-b.html", "--mcp",
                "--plan", "${__dirname}/server/shop-b.json", "--param", "region=DE",
                "--recipe", "${__dirname}/server/shop-b-recipe.json",
            ],
        }},
    }
    with zipfile.ZipFile(path, "x", zipfile.ZIP_DEFLATED) as output:
        output.writestr("manifest.json", json.dumps(manifest))
        for file in sorted(folder.rglob("*")):
            if file.is_file():
                output.write(file, "server/" + file.relative_to(folder).as_posix())


def formula(archives):
    blocks = []
    for target, (os_name, arch) in TARGETS.items():
        path = archives[target]
        system = "macos" if os_name == "darwin" else "linux"
        cpu = "arm64" if arch == "arm64" else "x86_64"
        blocks.append(f'''  on_{system} do
    depends_on arch: :{cpu}
    url "{path.as_uri()}"
    sha256 "{digest(path)}"
  end
''')
    return f'''class SkrapePilot < Formula
  desc "Local extraction CLI protocol pilot"
  homepage "https://skrape.it/"
  version "{VERSION}"

{chr(10).join(blocks)}
  def install
    libexec.install Dir["*"]
    bin.install_symlink libexec/"skrape"
  end

  test do
    result = shell_output("#{{bin}}/skrape extract #{{libexec}}/shop-b.html --css '#offer' --attr data-eur-cents")
    assert_match "39900", result
  end
end
'''


def stage(root, output, key, checksums):
    archives = {target: root / target / "dom-cli" / f"skrape-single-{target}.tar.gz" for target in TARGETS}
    for target, path in archives.items():
        verify(path, checksums[target], key)
    output.mkdir()
    packages = {}
    for target, (os_name, arch) in TARGETS.items():
        platform = f"{os_name}-{arch}"
        package = output / platform
        package.mkdir()
        payload = package / "payload"
        sha = unpack(archives[target], payload)
        name = f"@skrapeit/pilot-{platform}"
        packages[platform] = {"name": name, "sha256": sha}
        metadata = {"name": name, "version": VERSION, "private": True, "os": [os_name], "cpu": [arch]}
        if os_name == "linux":
            metadata["libc"] = ["glibc"]
        write_json(package / "package.json", metadata)
        bundle(payload, os_name, arch, output / f"{platform}.mcpb")
    launcher = output / "launcher"
    launcher.mkdir()
    write_json(launcher / "package.json", {
        "name": "@skrapeit/pilot", "private": True, "version": VERSION, "bin": {"skrape": "skrape.cjs"},
        "optionalDependencies": {item["name"]: VERSION for item in packages.values()},
    })
    write_json(launcher / "targets.json", packages)
    shutil.copyfile(HERE / "skrape.cjs", launcher / "skrape.cjs")
    (launcher / "skrape.cjs").chmod(0o755)
    (output / "skrape-pilot.rb").write_text(formula(archives))
    shutil.copyfile(HERE / "Dockerfile", output / "linux-x64/Dockerfile")
    write_json(output / "checksums.json", {p.name: digest(p) for p in sorted(output.glob("*.mcpb"))})


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tests", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--key", required=True, type=Path)
    parser.add_argument("--macos", required=True)
    parser.add_argument("--linux", required=True)
    args = parser.parse_args()
    stage(args.tests.resolve(), args.output, args.key, dict(macosArm64=args.macos, linuxX64=args.linux))
