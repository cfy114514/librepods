#!/usr/bin/env python3
"""Build the Rust host library and compare release-note drawing commands on the JVM."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import render, run


def sources(here, source, args, build):
    screen = (source / "presentation/screens/ReleaseNotesScreen.kt").read_text(encoding="utf-8")
    paths = screen[screen.index("fun createTopWavyRectPath("):]
    check = build / "CardShapeRegression.kt"
    check.write_text(render((here / "CardShapeRegression.kt.in").read_text(encoding="utf-8"), {"PATH_FUNCTIONS": paths}), encoding="utf-8")
    return [check, here / "Path.kt"]


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.presentation.screens.CardShapeRegressionKt", sources, requires_rust=True)
