#!/usr/bin/env python3
"""Exercise the production bottom sheet's backdrop and effect inputs on the JVM."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import between, print_sources, render, run


def collect_sources(here, source, args, build):
    path = source / "presentation/components/StyledBottomSheet.kt"
    sheet = path.read_text(encoding="utf-8")
    production = {
        "PAGE_BACKDROP": between(sheet, "internal val LocalSheetPageBackdrop", "@Composable\ninternal fun SettingsBottomSheet("),
        "STYLED_SHEET": sheet[sheet.index("@OptIn(ExperimentalMaterial3Api::class)"):],
    }
    generated = build / "GlassSheetRegression.kt"
    generated.write_text(render((here / "GlassSheetRegression.kt.in").read_text(encoding="utf-8"), production),
                         encoding="utf-8")
    print_sources(path)
    return [generated]


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.presentation.components.GlassSheetRegressionKt", collect_sources)
