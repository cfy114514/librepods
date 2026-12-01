#!/usr/bin/env python3
"""Build the Rust host library and compare release-note drawing commands on the JVM."""
import os
from pathlib import Path
import subprocess
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import render, run


def sources(here, source, args, build):
    crate = args.android_root.resolve() / "app/src/main/rust"
    target = build / "target"
    subprocess.run(["cargo", "build", "--locked", "--target-dir", target], cwd=crate, check=True)
    os.environ["JAVA_TOOL_OPTIONS"] = os.environ.get("JAVA_TOOL_OPTIONS", "") + f' "-Djava.library.path={target / "debug"}"'

    screen = (source / "presentation/screens/ReleaseNotesScreen.kt").read_text()
    paths = screen[screen.index("fun createTopWavyRectPath("):]
    check = build / "CardShapeRegression.kt"
    check.write_text(render((here / "CardShapeRegression.kt.in").read_text(), {"PATH_FUNCTIONS": paths}))
    return [check, here / "Path.kt"]


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.presentation.screens.CardShapeRegressionKt", sources)
