#!/usr/bin/env python3
"""Compile the production BLE manager and run timestamp-ordering JVM regressions."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import run
from regression_sources import ble_manager_sources


def collect_sources(here, source, args, build):
    sources = [*ble_manager_sources(source, here.parent), here / "BleScanOrderingRegression.kt"]
    print(f"Compiling production source: {sources[0]}", flush=True)
    return sources


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.bluetooth.BleScanOrderingRegressionKt", collect_sources,
        rust_bridge="bluetooth/NativeBleStatus.kt")
