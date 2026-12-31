"""Generate private C interop inputs from the worker in the staged JVM publication."""
from hashlib import sha256
from pathlib import Path
import sys
import zipfile

root = Path("cli/build/dom")
with zipfile.ZipFile(sys.argv[1]) as archive:
    prefix = "it/skrape/dom/"
    sums = {name: digest for digest, name in (line.split() for line in
            archive.read(prefix + "SHA256SUMS").decode().splitlines())}
    for target in ("macosArm64", "linuxX64"):
        payload = archive.read(prefix + target)
        digest = sha256(payload).hexdigest()
        if not 0 < len(payload) <= 32 * 1024 * 1024 or digest != sums[target]:
            raise ValueError(f"Unverified worker for {target}")
        for layout in ("companion", "embedded"):
            directory = root / layout / target
            directory.mkdir(parents=True, exist_ok=True)
            with (directory / "image.h").open("w") as out:
                print(f'#define CLI_DIGEST "{digest}"', file=out)
                print(f"#define CLI_LENGTH {len(payload)}", file=out)
                print(f"#define CLI_EMBEDDED {int(layout == 'embedded')}", file=out)
                if layout == "embedded":
                    print("static const unsigned char cli_image[] =", file=out)
                    for i in range(0, len(payload), 256):
                        chunk = payload[i:i+256]
                        print('"\\x' + '\\x'.join(chunk.hex(' ').split()) + '"', file=out)
                    print(";", file=out)
        path = root / "payload" / target
        path.mkdir(parents=True, exist_ok=True)
        (path / "skrape-worker").write_bytes(payload)
        for notice in ("NATIVE-NOTICES.txt", "THIRD-PARTY-NOTICES.txt", "POLYWASM-LICENSE", "QUICKJS-LICENSE"):
            (path / notice).write_bytes(archive.read(prefix + notice))
