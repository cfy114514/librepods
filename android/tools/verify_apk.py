"""Check the actual FOSS package before upload, signing or publication."""

import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile

RELEASE_CERTIFICATE = "307239d0eba8708609ff4da13d45ebc59f48d14f641a94f3cbe999f375da5b1d"
ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
LIBRARIES = ("liblibrepods_core.so", "libhiddenapi.so", "libfluoride_hooks.so")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def check_metadata(metadata, kind):
    lines = metadata.splitlines()
    package = dict(re.findall(r"(\w+)='([^']*)'", lines[0]))
    require(package.get("name") == "me.kavishdevar.librepods", "Unexpected Android package")
    debug = kind == "debug"
    require(("application-debuggable" in lines) == debug, "Unexpected debuggable flag")
    version = package["versionName"]
    pattern = r"\d+\.\d+\.\d+(?:-(?:alpha|beta|rc)\.\d+)?" + ("-debug" if debug else "")
    require(re.fullmatch(pattern, version), "Unexpected FOSS version")
    return version


def check_signer(output, kind):
    # Build tools 36 use 'Signer #1', while 37 label certificates by signing scheme.
    fingerprints = re.findall(r"^.*?Signer(?: #\d+)?:? certificate SHA-256 digest: ([0-9a-fA-F]{64})$",
                              output, re.MULTILINE)
    unique = {fingerprint.lower() for fingerprint in fingerprints}
    require(len(unique) == 1, "Expected exactly one signing identity")
    require((RELEASE_CERTIFICATE in unique) == (kind == "release"), "Unexpected signing identity")


def verify(apk, kind, *, checksums=None, tools=None):
    if checksums is not None:
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        require(checksums.read_text().split() == [digest, apk.name], "APK checksum mismatch")

    tools = tools or Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0"
    if kind != "unsigned":
        cert = subprocess.check_output([tools / "apksigner", "verify", "--print-certs", apk], text=True)
        check_signer(cert, kind)
    subprocess.run([tools / "zipalign", "-c", "-P", "16", "4", apk], check=True)
    with ZipFile(apk) as package:
        for abi in ABIS:
            for library in LIBRARIES:
                path = f"lib/{abi}/{library}"
                require(package.getinfo(path).file_size > 0, f"Empty library {path}")
        require(package.testzip() is None, "Damaged APK")
    metadata = subprocess.check_output([tools / "aapt2", "dump", "badging", apk], text=True)
    return check_metadata(metadata, kind)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("kind", choices=["debug", "unsigned", "release"])
    parser.add_argument("apk", type=Path)
    parser.add_argument("--tools", type=Path)
    parser.add_argument("--checksums", type=Path)
    args = parser.parse_args()
    print(verify(args.apk, args.kind, tools=args.tools, checksums=args.checksums))
