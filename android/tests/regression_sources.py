"""Kotlin inputs shared by standalone Android service regressions."""
from regression_jvm import between


def ble_manager_sources(source, tests):
    bluetooth = source / "bluetooth"
    sources = [bluetooth / (name + ".kt") for name in (
        "BLEManager", "BleAdvertisementDeduplicator", "BleLidState", "BleMaintenanceTask",
        "AirPodsProximityModels", "CachedRpaVerifier", "CachedProximityDecryptor")]
    # Pre-fix snapshots perform observation ordering directly inside the manager.
    return [*sources, *sorted(bluetooth.glob("BleObservationOrder.kt")), *bluetooth.glob("PopupLidCheckpoint.kt"),
            source / "utils/BluetoothCryptography.kt",
            *sorted((tests / "ble-scan-ordering/stubs").glob("*.kt"))]


def battery_identity_source(path, build):
    declaration = between(path.read_text(encoding="utf-8"), "internal fun batteryHistoryIdentity(", "internal fun canRecordBleBattery(")
    generated = build / "Identity.kt"
    generated.write_text("package me.kavishdevar.librepods.data\n\n" + declaration + "\n", encoding="utf-8")
    return generated


def virtual_time_sources(here):
    # Fixtures follow the runner even when --android-root selects a historical implementation.
    test = here.parents[1] / "app/src/test/java/me/kavishdevar/librepods"
    return [test / "QueuedTestDispatcher.kt", test / "VirtualTimeDispatcher.kt"]
