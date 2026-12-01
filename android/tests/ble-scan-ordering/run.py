#!/usr/bin/env python3
"""Compile the production BLE manager and run timestamp-ordering JVM regressions."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import run


def collect_sources(here, source, args, build):
    sources = [source / ('bluetooth/' + name + '.kt') for name in (
        'BLEManager', 'BleAdvertisementDeduplicator', 'BleLidState', 'BleMaintenanceTask',
        'AirPodsProximityModels', 'CachedRpaVerifier', 'CachedProximityDecryptor')]
    # The harness can also verify the pre-fix tree, which has no observation helper.
    sources += sorted((source / 'bluetooth').glob('BleObservationOrder.kt'))
    sources += [source / 'utils/BluetoothCryptography.kt', *sorted((here / 'stubs').glob('*.kt')),
                here / 'BleScanOrderingRegression.kt']
    print(f"Compiling production source: {sources[0]}", flush=True)
    return sources


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.bluetooth.BleScanOrderingRegressionKt", collect_sources,
        rust_bridge="bluetooth/NativeBleStatus.kt")
