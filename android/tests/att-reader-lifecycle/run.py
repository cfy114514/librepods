#!/usr/bin/env python3
"""Run ATT JVM tests with Java and cached Kotlin >= 2.2; no Gradle or downloads."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import run


def collect_sources(here, source, args, build):
    sources = [source / "bluetooth/ATTManager.kt", source / "bluetooth/AttResponseMailbox.kt",
               source / "bluetooth/BoundPacketWriter.kt", source / "utils/OwnedCallbackSlot.kt"]
    sources += sorted((here / "stubs").glob("*.kt")) + [here / "AttReaderLifecycleRegression.kt"]
    print(f"Compiling production source: {sources[0]}", flush=True)
    return sources


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.bluetooth.AttReaderLifecycleRegressionKt", collect_sources,
        rust_bridge="bluetooth/NativeAtt.kt")
