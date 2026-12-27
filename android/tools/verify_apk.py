"""Check the actual FOSS package before upload, signing or publication."""

import argparse
import hashlib
import os
from pathlib import Path
import re
import struct
import subprocess
from zipfile import ZipFile

RELEASE_CERTIFICATE = "307239d0eba8708609ff4da13d45ebc59f48d14f641a94f3cbe999f375da5b1d"
# ELF class, machine and minimum PT_LOAD alignment for each Android ABI.
ABIS = {
    "arm64-v8a": (2, 183, 16384),
    "armeabi-v7a": (1, 40, 4096),
    "x86": (1, 3, 4096),
    "x86_64": (2, 62, 16384),
}
LIBRARIES = ("liblibrepods_core.so", "libhiddenapi.so", "libfluoride_hooks.so")
SUPPORTED_LOCALES = {"en", "de", "es", "fr", "hi", "it", "ja", "ko", "pt", "ru", "tr", "uk", "vi", "zh-CN", "zh-TW"}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def check_native_library(abi, name, data):
    """ZIP entry alignment and the loadable ELF segments are separate requirements."""
    elf_class, machine, page = ABIS[abi]
    wide = elf_class == 2
    header = struct.Struct("<16sHHIQQQIHHHHHH" if wide else "<16sHHIIIIIHHHHHH")
    program = struct.Struct("<IIQQQQQQ" if wide else "<IIIIIIII")
    require(len(data) >= header.size, f"Truncated ELF header in {name}")
    fields = header.unpack_from(data)
    ident, kind, arch = fields[:3]
    require(ident[:6] == b"\x7fELF" + bytes((elf_class, 1)) and arch == machine and kind == 3,
            f"Expected a little-endian {abi} shared library in {name}")
    offset, stride, count = fields[5], fields[9], fields[10]
    require(stride == program.size and header.size <= offset and offset + count * stride <= len(data),
            f"Invalid ELF program headers in {name}")
    loads = 0
    for i in range(count):
        entry = program.unpack_from(data, offset + i * stride)
        if entry[0] != 1:  # PT_LOAD
            continue
        loads += 1
        start, address, _, size, memory = entry[2:7] if wide else entry[1:6]
        align = entry[-1]
        require(align >= page and align & (align - 1) == 0 and (start - address) % align == 0,
                f"Invalid load alignment in {name} for {page}-byte pages")
        require(size <= memory and start + size <= len(data), f"Truncated load segment in {name}")
    require(loads > 0, f"No loadable segment in {name}")


def check_permissions(metadata):
    # Inspect the final APK, including permissions contributed by transitive dependencies.
    entries = re.findall(
        r"^uses-permission(?:-sdk-?\d+)?:[ \t]+name='([^'\n]+)'(.*)$", metadata, re.MULTILINE
    )
    permissions = {name for name, _ in entries}
    forbidden = permissions.intersection({
        "com.android.vending.BILLING",
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
        "android.permission.FOREGROUND_SERVICE_LOCATION",
    })
    forbidden.update(p for p in permissions if p.startswith("android.permission.REQUEST_COMPANION_"))
    require(not forbidden, f"Unexpected FOSS permissions: {sorted(forbidden)}")
    for name in ("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN"):
        require("android.permission." + name in permissions, f"Missing Bluetooth permission: {name}")
    for name, attributes in entries:
        if name == "android.permission.BLUETOOTH_SCAN":
            require("usesPermissionFlags='neverForLocation'" in attributes.split(),
                    "Nearby scans must retain neverForLocation")


def check_metadata(metadata, kind):
    lines = metadata.splitlines()
    require(lines and lines[0].startswith("package: "), "Missing package metadata")
    package = dict(re.findall(r"(\w+)='([^']*)'", lines[0]))
    preview = kind == "preview"
    package_id = "me.kavishdevar.librepods" + (".preview" if preview else "")
    require(package.get("name") == package_id, "Unexpected Android package")
    if preview:
        require("application-label:'LibrePods FOSS Test'" in lines, "Unexpected preview app label")
    debug = kind == "debug"
    require(("application-debuggable" in lines) == debug, "Unexpected debuggable flag")
    version = package.get("versionName", "")
    pattern = r"(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)(?:-(alpha|beta|rc)\.([1-9][0-9]?))?"
    pattern += "-debug" if debug else "-foss-preview" if preview else ""
    match = re.fullmatch(pattern, version)
    require(match, "Unexpected FOSS version")
    raw = package.get("versionCode", "")
    require(re.fullmatch(r"[1-9][0-9]{0,9}", raw) and int(raw) <= 2_100_000_000, "Unexpected version code")
    major, minor, patch = map(int, match.groups()[:3])
    code = int(raw)
    if major >= 2 or code >= 200_000_000:
        # Mirror buildSrc's versioning.gradle.kts. A new display name on an old
        # build number breaks upgrades and could skip version-gated APK checks.
        stage = {"alpha": 0, "beta": 1, "rc": 2, None: 3}[match[4]]
        base = major * 100_000_000 + minor * 1_000_000 + patch * 10_000 + stage * 100
        require(1 <= code - base <= 99 and (not match[5] or int(match[5]) == code - base),
                "Version code does not match the FOSS version")
        require("minSdkVersion:'33'" in lines and "targetSdkVersion:'37'" in lines, "Unexpected FOSS SDK range")
    return version


def xml_nodes(dump, name):
    """Read immediate attributes from aapt2's compiled XML, before any child elements."""
    pattern = rf"^[ \t]*E: {re.escape(name)} .*\n((?:[ \t]*A: .*(?:\n|$))*)"
    for attrs in re.findall(pattern, dump, re.MULTILINE):
        yield {key: value.strip('"') for key, value in re.findall(
            r'android:(\w+)\(0x[0-9a-fA-F]+\)=("[^"]*"|\S+)', attrs
        )}


def compiled_xml(resources, ref, kind):
    """Resolve the actual APK path, including R8 renaming and API-specific alternatives."""
    require(re.fullmatch(r"@0x[\da-fA-F]+", ref or ""), f"Missing {kind} reference")
    block = re.search(rf"resource {ref[1:]} {kind}/\S+((?:\s+\([^\n]*)+)", resources)
    paths = re.findall(r"\(file\) (\S+) type=XML", block[1]) if block else []
    require(paths, f"Missing compiled {kind} XML for {ref}")
    return paths


def check_app_resources(manifest, resources, read_xml):
    companion = [item for item in xml_nodes(manifest, "uses-feature")
                 if item.get("name") == "android.software.companion_device_setup"]
    require(len(companion) == 1 and companion[0].get("required") == "false",
            "Companion device setup must be optional")
    apps = list(xml_nodes(manifest, "application"))
    require(len(apps) == 1, "Missing application metadata")
    app = apps[0]
    for key in ("icon", "roundIcon"):
        for path in compiled_xml(resources, app.get(key), "mipmap"):
            icon = read_xml(path)
            require(len(list(xml_nodes(icon, "adaptive-icon"))) == 1, f"Missing adaptive {key}")
            for layer in ("background", "foreground", "monochrome"):
                nodes = list(xml_nodes(icon, layer))
                require(len(nodes) == 1, f"Missing {key} {layer}")
                compiled_xml(resources, nodes[0].get("drawable"), "drawable")

    for path in compiled_xml(resources, app.get("localeConfig"), "xml"):
        config = read_xml(path)
        tags = [node.get("name") for node in xml_nodes(config, "locale")]
        require(len(tags) == len(set(tags)) and set(tags) == SUPPORTED_LOCALES,
                f"Unexpected app languages in {path}: {tags}")


def check_listening_shortcut(manifest, resources, read_xml, kind):
    # A launcher takes targetPackage literally, including a compiled @string ID.
    # The preview must resolve within its own application ID, even with R8 file renaming.
    namespace = "me.kavishdevar.librepods"
    target = namespace + ".shortcuts.ListeningShortcutActivity"
    entry = [node for node in xml_nodes(manifest, "activity") if node.get("name") == target]
    require(len(entry) == 1 and entry[0].get("exported") == "false", "Expected private shortcut activity")
    refs = [node.get("resource") for node in xml_nodes(manifest, "meta-data")
            if node.get("name") == "android.app.shortcuts"]
    require(len(refs) == 1 and re.fullmatch(r"@0x[\da-fA-F]+", refs[0] or ""), "Missing shortcut metadata")
    files = compiled_xml(resources, refs[0], "xml")
    require(len(files) == 1, "Missing compiled shortcut XML")
    shortcuts = read_xml(files[0])
    ids = [node for node in xml_nodes(shortcuts, "shortcut") if node.get("shortcutId") == "toggle_listening_mode"]
    require(len(ids) == 1 and ids[0].get("enabled") == "true", "Missing listening shortcut")
    intents = [node for node in xml_nodes(shortcuts, "intent") if node.get("targetClass") == target]
    package = namespace + (".preview" if kind == "preview" else "")
    require(len(intents) == 1 and intents[0].get("targetPackage") == package and
            intents[0].get("action") == namespace + ".action.TOGGLE_LISTENING_MODE", "Broken listening shortcut intent")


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
        paths = set()
        for entry in package.infolist():
            path = entry.filename
            if not path.startswith("lib/") or not path.endswith(".so"):
                continue
            require(path not in paths, f"Duplicate library {path}")
            paths.add(path)
            abi = path.split("/")[1]
            require(abi in ABIS, f"Unexpected native ABI in {path}")
            check_native_library(abi, path, package.read(entry))
        for abi in ABIS:
            for library in LIBRARIES:
                path = f"lib/{abi}/{library}"
                require(path in paths, f"Missing library {path}")
        require(package.testzip() is None, "Damaged APK")
    metadata = subprocess.check_output([tools / "aapt2", "dump", "badging", apk], text=True)
    check_permissions(metadata)
    version = check_metadata(metadata, kind)
    # The previous release did not declare a listening shortcut.
    if int(re.search(r"versionCode='(\d+)'", metadata.splitlines()[0])[1]) >= 200000005:
        def read_xml(path):
            return subprocess.check_output([tools / "aapt2", "dump", "xmltree", "--file", path, apk], text=True)

        resources = subprocess.check_output([tools / "aapt2", "dump", "resources", apk], text=True)
        manifest = read_xml("AndroidManifest.xml")
        check_listening_shortcut(manifest, resources, read_xml, kind)
        check_app_resources(manifest, resources, read_xml)
    return version


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("kind", choices=["debug", "unsigned", "release", "preview"])
    parser.add_argument("apk", type=Path)
    parser.add_argument("--tools", type=Path)
    parser.add_argument("--checksums", type=Path)
    args = parser.parse_args()
    print(verify(args.apk, args.kind, tools=args.tools, checksums=args.checksums))
