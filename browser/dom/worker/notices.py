from pathlib import Path

# Only the linked native runtime and embedded JS engine are distributed.
licenses = Path(Path("build/konan.txt").read_text().strip()) / "licenses"


def read(path):
    return path.read_text(encoding="utf-8").strip()


def section(title, text):
    print(f"--- {title} ---\n\n{text}\n")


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
