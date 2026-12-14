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


core_modules = (
    root,
    f"{root}-assertions",
    f"{root}-dsl",
    f"{root}-fetcher-base",
    f"{root}-fetcher-async",
    f"{root}-html-parser",
)
html_matchers = f"{root}-assertions-kotlinx-html"
kmp_modules = (*core_modules, html_matchers, browser, f"{browser}-remote", f"{browser}-webview")
browser_backends = {
    f"{browser}-{backend}": ".jar" for backend in ("htmlunit", "playwright", "cdp", "lightpanda", "moli")
}
artifacts = browser_backends.copy()
artifacts.update({f"{root}-extension-{name}": ".jar" for name in ("ktor", "mock-mvc")})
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
    metadata = json.loads(published_file(artifact, ".module").read_text())
    pom = ElementTree.parse(published_file(artifact, ".pom"))
    if metadata["component"]["module"] in core_modules:
        dependencies = {
            (dep["group"], dep["module"])
            for variant in metadata["variants"] for dep in variant.get("dependencies", [])
        }
        dependencies.update(
            (dep.findtext("{*}groupId"), dep.findtext("{*}artifactId"))
            for dep in pom.findall(".//{*}dependency")
        )
        for group, name in dependencies:
            if metadata["component"]["module"] == f"{root}-html-parser" and (
                (group == "it.skrape" and name.startswith(f"{root}-fetcher-")) or group == "io.ktor"
            ):
                raise SystemExit(f"{artifact}: unexpected HTTP dependency on {group}:{name}")
            if (group == "it.skrape" and name.startswith(html_matchers)) or (
                group == "org.jetbrains.kotlinx" and name.startswith("kotlinx-html")
            ):
                raise SystemExit(f"{artifact}: unexpected dependency on {group}:{name}")
    artifact_id = pom.findtext("{*}artifactId")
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
