import json
import sys
from pathlib import Path
from xml.etree import ElementTree


repository, version = Path(sys.argv[1]), sys.argv[2]
group_path = repository / "it" / "skrape"
root = "skrapeit"
targets = {
    f"{root}-jvm": ".jar",
    f"{root}-android": ".aar",
    f"{root}-iosarm64": ".klib",
    f"{root}-iossimulatorarm64": ".klib",
    f"{root}-js": ".klib",
}


def published_file(artifact, suffix):
    path = group_path / artifact / version / f"{artifact}-{version}{suffix}"
    if not path.is_file() or path.stat().st_size == 0:
        raise SystemExit(f"Missing publication file: {path}")
    return path


remote = f"{root}-remote"
remote_targets = {artifact.replace(root, remote, 1): binary for artifact, binary in targets.items()}
for artifact, variants in ((root, targets), (remote, remote_targets)):
    metadata = json.loads(published_file(artifact, ".module").read_text())
    redirects = {variant["available-at"]["module"] for variant in metadata["variants"] if "available-at" in variant}
    if redirects != variants.keys():
        raise SystemExit(f"{artifact}: expected target variants {sorted(variants)}, found {sorted(redirects)}")

browser_backends = {
    f"{root}-{backend}": ".jar" for backend in ("htmlunit", "playwright", "cdp", "lightpanda")
}
for artifact, binary in {root: ".jar", remote: ".jar", **targets, **remote_targets, **browser_backends}.items():
    published_file(artifact, binary)
    published_file(artifact, "-sources.jar")
    published_file(artifact, "-javadoc.jar")
    published_file(artifact, ".module")
    ElementTree.parse(published_file(artifact, ".pom"))

for backend in ("cdp", "lightpanda"):
    pom = ElementTree.parse(published_file(f"{root}-{backend}", ".pom"))
    dependencies = pom.findall(".//{*}dependency/{*}groupId")
    if any(group.text == "com.microsoft.playwright" for group in dependencies):
        raise SystemExit(f"{backend} unexpectedly requires Playwright")

print(f"Verified it.skrape:{root}:{version} and all {len(targets)} target publications")
print(f"Verified it.skrape:{remote}:{version} and all {len(remote_targets)} target publications")
print(f"Verified JVM browser backend publications for {version}: {', '.join(browser_backends)}")
