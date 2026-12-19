#!/usr/bin/env python3
"""Compile and exercise the complete production PopupWindow without Gradle or a device."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from overlay_sources import overlay_dependencies, platform_sources, resource_source


def main():
    here = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--android-root", type=Path, default=here.parents[1])
    parser.add_argument("--compiler-lib", type=Path)
    parser.add_argument("--case")
    parser.add_argument("--negative-controls", action="store_true")
    args = parser.parse_args()
    roots = [Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")), Path("/workspace/gradle-cache")]
    compilers = sorted({jar for root in roots for jar in root.glob(
        "wrapper/dists/gradle-*-bin/*/gradle-*/lib/kotlin-compiler-embeddable-*.jar")})
    lib = args.compiler_lib or (compilers[-1].parent if compilers else None)
    if lib is None:
        parser.error("A cached Gradle distribution Kotlin compiler is required; no downloads are performed")
    java = shutil.which("java")
    if not java:
        parser.error("java is required")
    android = args.android_root.resolve()
    root = android / "app/src/main/java/me/kavishdevar/librepods"
    popup = "presentation/overlays/PopupWindow.kt"
    content = "presentation/overlays/OverlayContent.kt"
    snapshot = {path.relative_to(root).as_posix(): path.read_bytes()
                for path in [root / popup, *overlay_dependencies(root)]}
    print(f"Android root: {android}", flush=True)
    for command in (["git", "rev-parse", "HEAD"],
                    ["git", "--no-optional-locks", "status", "--short", "--",
                     *(str(root / name) for name in snapshot)]):
        result = subprocess.run(command, cwd=android, check=True, text=True, stdout=subprocess.PIPE)
        print("Production source state: " + (result.stdout.strip() or "clean"), flush=True)
    for name, data in snapshot.items():
        print(f"Source SHA256 {hashlib.sha256(data).hexdigest()} {name}", flush=True)
    cp = os.pathsep.join(map(str, [*lib.glob("kotlin-stdlib-*.jar"), *lib.glob("annotations-*.jar")]))
    harness = {path.name: path.read_bytes() for path in [
        *platform_sources(here), here.parent / "platform/Log.kt", here / "PopupWindowIntegration.kt"]}

    def run(sources_snapshot, build, case=None, capture=False):
        sources = []
        for name, data in sources_snapshot.items():
            target = build / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
            sources.append(target)
        for name, data in harness.items():
            target = build / "harness" / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
            sources.append(target)
        sources.append(resource_source(build, sources))
        classes = build / "classes"
        subprocess.run([java, "-cp", str(lib / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", cp,
                        "-d", str(classes), *map(str, sources)], check=True)
        command = [java, "-cp", os.pathsep.join([str(classes), cp]),
                   "me.kavishdevar.librepods.presentation.overlays.PopupWindowIntegrationKt"]
        if case:
            command.append(case)
        return subprocess.run(command, text=True, stdout=subprocess.PIPE if capture else None,
                              stderr=subprocess.STDOUT if capture else None)

    with tempfile.TemporaryDirectory(prefix="librepods-popup-window-") as temp:
        build = Path(temp)
        result = run(snapshot, build / "baseline", args.case)
        if result.returncode or not args.negative_controls:
            raise SystemExit(result.returncode)
        mutations = (
            ("skip_failed_open_cleanup", content, "if (!opened) close(immediate = true) {}", "if (!opened) Unit",
             "receiver_registration_failure_rolls_back_attachment", "Overlay leaked"),
            ("skip_visibility_restore", content, "view.isVisible = true", "// Deliberately leave the view hidden",
             "closed_window_reopens_visible_with_fresh_resources", "Reopened window remains hidden"),
            ("ignore_outside_touch", popup, "if (outside) close()\n            outside", "false",
             "outside_touch_dismisses_window", "Outside touch was ignored"),
            ("lose_partial_registration", content, "updates?.register()",
             "val receiver = updates\n            updates = null\n            receiver?.register()\n            updates = receiver",
             "partial_receiver_registration_failure_releases_dispatcher", "Battery receiver leaked"),
        )
        for control, name, original, replacement, case, assertion in mutations:
            source = snapshot[name].decode().replace("\r\n", "\n")
            if source.count(original) != 1:
                parser.error(f"Negative-control anchor changed: {control}; no production sources were edited")
            broken = dict(snapshot)
            broken[name] = source.replace(original, replacement).encode()
            result = run(broken, build / control, case, capture=True)
            expected = f"FAIL {case}: {assertion}"
            if result.returncode == 0 or expected not in result.stdout.splitlines():
                print(result.stdout, flush=True)
                raise SystemExit(f"Negative control did not fail its intended assertion: {control}")
            print(f"PASS negative_control_{control}: {expected}", flush=True)


if __name__ == "__main__":
    main()
