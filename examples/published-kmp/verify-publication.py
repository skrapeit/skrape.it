from io import BytesIO
import json
import sys
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile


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

parser_modules = {f"{root}-html-parser", f"{root}-dsl"}
parser_targets = {
    **targets,
    **dict.fromkeys((
        "iosx64", "macosarm64", "linuxarm64", "linuxx64", "mingwx64",
        "watchosarm64", "watchosdevicearm64", "watchossimulatorarm64",
        "tvosarm64", "tvossimulatorarm64", "wasm-js", "wasm-wasi",
    ), ".klib"),
}


def targets_for(artifact):
    return parser_targets if artifact in parser_modules else targets


def published_file(artifact, suffix):
    path = group_path / artifact / version / f"{artifact}-{version}{suffix}"
    if not path.is_file() or path.stat().st_size == 0:
        raise SystemExit(f"Missing publication file: {path}")
    return path


def verify_ktor(artifact, metadata, pom):
    module = metadata["component"]["module"]
    client = {"ktor-client-core"} if module in {f"{root}-fetcher-async", f"{root}-extension-ktor"} else set()
    internal = {
        f"{root}-fetcher-async": {"ktor-client-engine-defaults"},
        f"{root}-fetcher-base": {"ktor-http"},
        browser: {"ktor-http"},
    }.get(module, set())
    native = artifact.endswith(("-iosarm64", "-iossimulatorarm64"))
    # Kotlin metadata and Native link variants include implementation dependencies.
    for variant in metadata["variants"]:
        if "available-at" in variant or "sources" in variant["name"].lower():
            continue
        usage = variant["attributes"].get("org.gradle.usage", "")
        expected = client if usage.endswith("-api") and not native else client | internal
        actual = {d["module"] for d in variant.get("dependencies", []) if d["group"] == "io.ktor"}
        if actual != expected:
            raise SystemExit(f"{artifact} {variant['name']}: expected Ktor {expected}, found {actual}")

    # The KMP root POM lists its dependencies at runtime. Android uses JVM Ktor coordinates.
    target = artifact.removeprefix(module).replace("-android", "-jvm") if module in kmp_modules else "-jvm"
    aggregate = module in kmp_modules and artifact == module
    expected = {
        (name + target, "compile" if native or (name in client and not aggregate) else "runtime")
        for name in client | internal
    }
    actual = {
        (d.findtext("{*}artifactId"), d.findtext("{*}scope", "compile"))
        for d in pom.findall(".//{*}dependency") if d.findtext("{*}groupId") == "io.ktor"
    }
    if actual != expected:
        raise SystemExit(f"{artifact} POM: expected Ktor {expected}, found {actual}")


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
    variants = {f"{artifact}-{target}": binary for target, binary in targets_for(artifact).items()}
    metadata = json.loads(published_file(artifact, ".module").read_text())
    destinations = [variant["available-at"] for variant in metadata["variants"] if "available-at" in variant]
    if any((target["group"], target["version"]) != ("it.skrape", version) for target in destinations):
        raise SystemExit(f"{artifact}: expected all variant redirects to use it.skrape at {version}")
    redirects = {target["module"] for target in destinations}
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
    component = metadata["component"]
    if (component["group"], component["version"]) != ("it.skrape", version):
        raise SystemExit(f"{artifact}: unexpected Gradle module coordinates")
    if (pom.findtext("{*}groupId"), pom.findtext("{*}version")) != ("it.skrape", version):
        raise SystemExit(f"{artifact}: expected it.skrape:{artifact}:{version} in the POM")
    if pom.findtext("{*}url") != "https://github.com/skrapeit/skrape.it/tree/master/docs/2.0":
        raise SystemExit(f"{artifact}: expected the versioned 2.0 documentation in the POM")
    verify_ktor(artifact, metadata, pom)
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
            if component["module"] in parser_modules:
                stdlib = group == "org.jetbrains.kotlin" and name.startswith("kotlin-stdlib")
                dsl = component["module"] == f"{root}-html-parser" and group == "it.skrape" and (
                    name == f"{root}-dsl" or name in {f"{root}-dsl-{t}" for t in parser_targets}
                )
                if not (stdlib or dsl):
                    raise SystemExit(f"{artifact}: unexpected parser dependency on {group}:{name}")
            if (group == "it.skrape" and name.startswith(html_matchers)) or (
                group == "org.jetbrains.kotlinx" and name.startswith("kotlinx-html")
            ):
                raise SystemExit(f"{artifact}: unexpected dependency on {group}:{name}")
    artifact_id = pom.findtext("{*}artifactId")
    if artifact_id != artifact:
        raise SystemExit(f"{artifact}: unexpected POM artifactId {artifact_id!r}")

# Verify the actual publication, including sources and Android's embedded classes.jar.
notice = "META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt"
source = Path(__file__).resolve().parents[2] / "html-parser/src/commonMain/resources" / notice
for module in [f"{root}-html-parser", *(f"{root}-html-parser-{t}" for t in parser_targets)]:
    for file in (group_path / module / version).iterdir():
        if file.suffix not in {".jar", ".klib", ".aar"}:
            continue
        with ZipFile(file) as package:
            if file.suffix == ".aar":
                with ZipFile(BytesIO(package.read("classes.jar"))) as classes:
                    bundled = classes.read(notice)
            else:
                path, = [name for name in package.namelist() if name.endswith(notice)]
                bundled = package.read(path)
            if bundled != source.read_bytes():
                raise SystemExit(f"Incorrect parser notice in {file.name}")

for backend in ("cdp", "lightpanda", "moli"):
    pom = ElementTree.parse(published_file(f"{browser}-{backend}", ".pom"))
    dependencies = pom.findall(".//{*}dependency/{*}groupId")
    if any(group.text == "com.microsoft.playwright" for group in dependencies):
        raise SystemExit(f"{backend} unexpectedly requires Playwright")

for artifact in kmp_modules:
    print(f"Verified it.skrape:{artifact}:{version} and all {len(targets_for(artifact))} target publications")
print(f"Verified JVM browser backend publications for {version}: {', '.join(browser_backends)}")
