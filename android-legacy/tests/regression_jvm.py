"""Compile a regression harness against cached Gradle libraries in a temporary directory."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile


def run(script, description, main_class, collect_sources, *, path_options=(), libraries=(), rust_bridge=None, requires_rust=False):
    here = Path(script).resolve().parent
    parser = argparse.ArgumentParser(description=description)
    parser.add_argument("--android-root", type=Path, default=here.parents[1])
    parser.add_argument("--compiler-lib", type=Path, help="Gradle distribution lib directory containing Kotlin compiler jars")
    for name, help_text in path_options:
        parser.add_argument(name, type=Path, help=help_text)
    args = parser.parse_args()
    compiler = args.compiler_lib
    if compiler is None:
        roots = (Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")), Path("/workspace/gradle-cache"))
        jars = sorted({p for root in roots for p in root.glob("wrapper/dists/gradle-*-bin/*/gradle-*/lib/kotlin-compiler-embeddable-*.jar")})
        if not jars:
            parser.error("No cached Kotlin compiler found; set GRADLE_USER_HOME or --compiler-lib. Nothing is downloaded.")
        compiler = jars[-1].parent
    if not any(compiler.glob("kotlin-compiler-embeddable-*.jar")):
        parser.error(f"Missing Kotlin compiler in {compiler}")
    java = shutil.which("java")
    if not java:
        parser.error("java is required")
    jars = []
    for pattern in ("kotlin-stdlib-*.jar", "annotations-*.jar", *libraries):
        matches = sorted(compiler.glob(pattern))
        if not matches:
            parser.error(f"Missing {pattern} in {compiler}")
        jars.extend(matches)
    classpath = os.pathsep.join(map(str, jars))
    source = args.android_root.resolve() / "app/src/main/java/me/kavishdevar/librepods"
    if callable(requires_rust):
        requires_rust = requires_rust(source)
    with tempfile.TemporaryDirectory(prefix=f"librepods-{here.name}-") as temporary:
        build = Path(temporary)
        sources = [here.parent / "platform/Log.kt", *collect_sources(here, source, args, build)]
        jvm_options = []
        bridge = source / rust_bridge if rust_bridge else None
        crate = args.android_root.resolve() / "app/src/main/rust"
        if bridge and bridge.is_file() and crate.is_dir():
            if bridge not in sources:
                sources.append(bridge)
            requires_rust = True
        if requires_rust:
            target = build / "cargo-target"
            subprocess.run(["cargo", "build", "--locked", "--offline", "--lib", "--target-dir", str(target)],
                           cwd=crate, env={**os.environ, "RUSTUP_AUTO_INSTALL": "0"}, check=True)
            jvm_options.append(f"-Djava.library.path={target / 'debug'}")
        for path in sources:
            if not path.is_file():
                parser.error(f"Missing source: {path}")
        classes = str(build / "classes")
        subprocess.run([java, "-cp", str(compiler / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", classpath,
                        "-d", classes, *map(str, sources)], check=True)
        result = subprocess.run([java, *jvm_options, "-cp", os.pathsep.join((classes, classpath)), main_class])
        raise SystemExit(result.returncode)


def print_sources(*paths):
    for path in paths:
        print(f"SOURCE {path} sha256={hashlib.sha256(path.read_bytes()).hexdigest()}", flush=True)


def between(text, start, end):
    for marker in (start, end):
        if text.count(marker) != 1:
            raise ValueError(f"Expected one source marker, found {text.count(marker)}: {marker!r}")
    first, last = text.index(start), text.index(end)
    if last <= first:
        raise ValueError(f"Source markers are out of order: {start!r}, {end!r}")
    return text[first:last].rstrip()


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f"Expected one replacement marker, found {text.count(old)}: {old!r}")
    return text.replace(old, new)


def render(content, replacements):
    for key, value in replacements.items():
        content = replace_once(content, f"@@{key}@@", value)
    if "@@" in content:
        raise ValueError("Unresolved template marker")
    return content
