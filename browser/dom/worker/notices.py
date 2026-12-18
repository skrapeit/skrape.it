from pathlib import Path

# Only the linked native runtime and embedded JS engine are distributed.
quickjs = Path("build/ng")
licenses = Path(Path("build/konan.txt").read_text().strip()) / "licenses"


def read(path):
    return path.read_text(encoding="utf-8").strip()


def section(title, text):
    print(f"--- {title} ---\n\n{text}\n")


# Additional file headers share the MIT terms in QUICKJS-LICENSE.
sources = ["quickjs.c", "quickjs-c-atomics.h", "libunicode.c", "libregexp.c", "dtoa.c", "list.h"]
copyrights = {
    line.removeprefix(" * ")
    for name in sources
    for line in read(quickjs / name).split("*/", 1)[0].splitlines()
    if line.startswith(" * Copyright")
}
section("QuickJS-NG (see QUICKJS-LICENSE)", "\n".join(sorted(copyrights)))

tables = read(quickjs / "libunicode-table.h")
start = tables.index("UNICODE LICENSE V3")
section("QuickJS-NG Unicode tables", tables[start:tables.index("*/", start)].strip())

for name in ("COPYRIGHT.txt", "LICENSE.txt", "NOTICE.txt"):
    section(f"Kotlin/Native · {name}", read(licenses / name))
for name in (
    "harmony_NOTICE.txt",
    "threetenbp_license.txt",
    "boost_LICENSE.txt",
    "libbacktrace_LICENSE.txt",
    "llvm_license.txt",
    "unicode_LICENSE.txt",
):
    section(f"Kotlin/Native · {name}", read(licenses / "third_party" / name))
