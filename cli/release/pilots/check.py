"""Run against the fresh output of the stagePilots Gradle task. Neither installs globally nor queries a registry."""
from pathlib import Path
import hashlib
import json
import os
import platform
import signal
import subprocess
import sys
import tempfile
import zipfile

TARGETS = (("darwin", "arm64"), ("linux", "x64"))


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def check(ok):
    if not ok:
        raise RuntimeError("distribution rehearsal failed")


def environment(work):
    return {"PATH": os.environ["PATH"], "HOME": str(work), "npm_config_offline": "true",
            "LANG": "en_US.UTF-8", "TMPDIR": tempfile.gettempdir()}


def run(*args, cwd, stdin=b"", status=0):
    child = subprocess.run(args, cwd=cwd, input=stdin, env=environment(cwd),
                           capture_output=True, timeout=60)
    if child.returncode != status:
        raise RuntimeError(f"{Path(args[0]).name} exited with {child.returncode} instead of {status}")
    return child.stdout


def exercise(binary, cwd, version):
    check(run(binary, "--version", cwd=cwd).strip() == f"skrape version {version}".encode())
    page = cwd / "path with spaces $.html"
    page.write_text("<h1>fixture</h1>")
    result = run(binary, "extract", page, "--css", "h1", "--one", cwd=cwd)
    check(json.loads(result)["results"][0]["rows"] == [{"value": "fixture"}])
    run(binary, "extract", "-", "--css", "h1", cwd=cwd, stdin=b"<p>none</p>", status=3)


def mcpb(root, platform_name, work, version):
    bundle = root / f"{platform_name}.mcpb"
    check(json.loads((root / "checksums.json").read_text())[bundle.name] == digest(bundle))
    with zipfile.ZipFile(bundle) as archive:
        manifest = json.loads(archive.read("manifest.json"))
        check(manifest["version"] == version)
        check(manifest["compatibility"]["platforms"] == [platform_name.split("-")[0]])
        command = manifest["server"]["mcp_config"]
        info = archive.getinfo(manifest["server"]["entry_point"])
        check(info.external_attr >> 16 & 0o111)
        check(hashlib.sha256(archive.read(info)).hexdigest() == digest(root / platform_name / "payload/skrape"))
        if work is None:
            return
        archive.extractall(work)
        executable = work / info.filename
        executable.chmod(0o755)
        argv = [arg.replace("${__dirname}", str(work)) for arg in [command["command"], *command["args"]]]
        check(argv[0] == str(executable) and "--allow-network" not in argv)
        frames = [
            {"id": 1, "method": "initialize", "params": {"protocolVersion": "2025-11-25",
                "clientInfo": {"name": "local-pilot", "version": version}, "capabilities": {}}},
            {"method": "notifications/initialized"},
            {"id": 2, "method": "tools/list"},
            {"id": 3, "method": "tools/call", "params": {"name": "browser_session", "arguments": {"op": "open"}}},
        ]
        lines = "".join(json.dumps(dict(frame, jsonrpc="2.0")) + "\n" for frame in frames)
        _, tools, reply = [json.loads(line)["result"] for line in run(*argv, cwd=work, stdin=lines.encode()).splitlines()]
        check(tools["tools"][0]["name"] == "browser_session")
        check(reply["structuredContent"]["observation"]["revision"] == 0)


def npm_packages(root, target, work, manager, version):
    work.mkdir()
    # Resolve both optional packages from tarballs so a cold lockfile covers both hosts.
    packages = {}
    for folder in ("darwin-arm64", "linux-x64", "launcher"):
        archive = run("npm", "pack", "--offline", "--ignore-scripts", "--silent", root / folder, cwd=work)
        metadata = json.loads((root / folder / "package.json").read_text())
        packages[metadata["name"]] = "file:" + archive.decode().strip()
    launcher = json.loads((root / "launcher/package.json").read_text())
    check(launcher["optionalDependencies"] == {f"@skrapeit/pilot-{os_name}-{arch}": version
                                               for os_name, arch in TARGETS})
    check(set(packages) == {"@skrapeit/pilot", *launcher["optionalDependencies"]})
    app = {"name": "pilot-check", "private": True,
           "dependencies": {"@skrapeit/pilot": packages.pop("@skrapeit/pilot")},
           "optionalDependencies": packages}
    (work / "package.json").write_text(json.dumps(app))
    runner = work / "node_modules/.bin/skrape"
    if manager == "npm":
        args = ["--offline", "--ignore-scripts", "--no-audit", "--no-fund", "--cache", work / "cache"]
        run("npm", "install", *args, cwd=work)
        exercise(runner, work, version)
        locked = json.loads((work / "package-lock.json").read_text())["packages"]
        for name in packages:
            check(locked["node_modules/" + name]["version"] == version)
        run("npm", "ci", *args, cwd=work)
    else:
        run("pnpm", "install", "--offline", "--ignore-scripts", "--store-dir", work / "store", cwd=work)
    exercise(runner, work, version)
    if manager != "npm":
        return
    # Passing arguments untouched and forwarding termination matter for stdio hosts.
    payload = root / target / "payload"
    with subprocess.Popen([runner, "session", payload / "shop-b.html", "--plan", payload / "shop-b.json",
                           "--recipe", payload / "shop-b-recipe.json", "--param", "region=DE", "--jsonl",
                           "--seconds", "8"], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, cwd=work, env=environment(work)) as process:
        process.stdin.write(b'{"op":"open"}\n')
        process.stdin.flush()
        check(json.loads(process.stdout.readline())["revision"] == 0)
        process.send_signal(signal.SIGTERM)
        check(process.wait(timeout=6) == 143)
    binary = work / "node_modules/@skrapeit" / f"pilot-{target}" / "payload/skrape"
    with binary.open("ab") as out:
        out.write(b"changed")
    run(runner, "--version", cwd=work, status=2)
    run("npm", "ci", *args, "--omit=optional", cwd=work)
    run(runner, "--version", cwd=work, status=2)
    run("npm", "uninstall", *args, "@skrapeit/pilot", *packages, cwd=work)
    check(not runner.exists())


def main(root):
    version = json.loads((root / "launcher/package.json").read_bytes())["version"]
    host = f"{sys.platform}-" + {"arm64": "arm64", "x86_64": "x64"}[platform.machine()]
    with tempfile.TemporaryDirectory(prefix="skrape pilot ") as temp:
        work = Path(temp)
        for os_name, arch in TARGETS:
            name = f"{os_name}-{arch}"
            mcpb(root, name, work if host == name else None, version)
        print("MCPB executable hashes, mode and local stdio passed")
        for manager in ("npm", "pnpm"):
            npm_packages(root, host, work / manager, manager, version)
            print(manager, "package passed")
        run("ruby", "-c", root / "skrape-pilot.rb", cwd=work)
        print("Formula syntax passed")


if __name__ == "__main__":
    main(Path(sys.argv[1]).resolve())
