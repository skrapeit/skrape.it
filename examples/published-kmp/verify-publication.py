import json
import sys
from pathlib import Path
from xml.etree import ElementTree


repository, version = Path(sys.argv[1]), sys.argv[2]
group_path = repository / "it" / "skrape"
root = "skrapeit"
browser = f"{root}-browser"
targets = {
    "jvm": ".jar",
    "android": ".aar",
    "iosarm64": ".klib",
    "iossimulatorarm64": ".klib",
    "js": ".klib",
}


def published_file(artifact, suffix):
    path = group_path / artifact / version / f"{artifact}-{version}{suffix}"
    if not path.is_file() or path.stat().st_size == 0:
        raise SystemExit(f"Missing publication file: {path}")
    return path


kmp_modules = (root, browser, f"{browser}-remote", f"{browser}-webview", f"{root}-kotlinx-html")
browser_backends = {
    f"{browser}-{backend}": ".jar" for backend in ("htmlunit", "playwright", "cdp", "lightpanda", "moli")
}
artifacts = browser_backends.copy()
artifacts.update({f"{root}-{name}": ".jar" for name in ("ktor-extension", "mock-mvc-extension")})
for artifact in kmp_modules:
    variants = {f"{artifact}-{target}": binary for target, binary in targets.items()}
    metadata = json.loads(published_file(artifact, ".module").read_text())
    redirects = {variant["available-at"]["module"] for variant in metadata["variants"] if "available-at" in variant}
    if redirects != variants.keys():
        raise SystemExit(f"{artifact}: expected target variants {sorted(variants)}, found {sorted(redirects)}")
    artifacts[artifact] = ".jar"
    artifacts.update(variants)

for artifact, binary in artifacts.items():
    published_file(artifact, binary)
    published_file(artifact, "-sources.jar")
    published_file(artifact, "-javadoc.jar")
    published_file(artifact, ".module")
    artifact_id = ElementTree.parse(published_file(artifact, ".pom")).findtext("{*}artifactId")
    if artifact_id != artifact:
        raise SystemExit(f"{artifact}: unexpected POM artifactId {artifact_id!r}")

for backend in ("cdp", "lightpanda", "moli"):
    pom = ElementTree.parse(published_file(f"{browser}-{backend}", ".pom"))
    dependencies = pom.findall(".//{*}dependency/{*}groupId")
    if any(group.text == "com.microsoft.playwright" for group in dependencies):
        raise SystemExit(f"{backend} unexpectedly requires Playwright")

for artifact in kmp_modules:
    print(f"Verified it.skrape:{artifact}:{version} and all {len(targets)} target publications")
print(f"Verified JVM browser backend publications for {version}: {', '.join(browser_backends)}")
