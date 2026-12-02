#!/usr/bin/env python3
"""Run ATT JVM tests with Java and cached Kotlin >= 2.2; no Gradle or downloads."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import between, print_sources, run


def collect_sources(here, source, args, build):
    manager = source / "bluetooth/ATTManager.kt"
    service = source / "services/AirPodsService.kt"
    sources = [manager, source / "bluetooth/AttResponseMailbox.kt",
               source / "bluetooth/BoundPacketWriter.kt", source / "utils/OwnedCallbackSlot.kt"]
    # Keep old source snapshots compilable, with their original unbound eager read.
    if "forceRefresh: Boolean = false" in manager.read_text(encoding="utf-8"):
        read = "manager.getCharacteristicIfCurrent(lease, handle, { true }, forceRefresh, timeoutMillis)"
    else:
        read = ("if (forceRefresh) manager.readCharacteristic(handle, timeoutMillis)\n"
                "    else manager.getCharacteristicIfCurrent(lease, handle) { true }")
    adapter = build / "AttReaderTestApi.kt"
    adapter.write_text(
        "package me.kavishdevar.librepods.bluetooth\n\n"
        "internal fun readForFixture(manager: ATTManagerv2, lease: ATTManagerv2.ReaderLease,\n"
        "    handle: ATTHandles, forceRefresh: Boolean, timeoutMillis: Long): ByteArray? =\n"
        f"    {read}\n",
        encoding="utf-8",
    )
    warmup_source = between(
        service.read_text(encoding="utf-8"), "                broadcastToApp(AirPodsNotifications.AIRPODS_ATT_CONNECTED)",
        "            }\n        } catch (e: Exception) {\n            if (connectionAttempts.isCurrent(connection)"
    )
    warmup = build / "AttStartupWarmup.kt"
    warmup.write_text(
        "package me.kavishdevar.librepods.bluetooth\n"
        "import android.bluetooth.BluetoothSocket\n\n"
        "private object AirPodsNotifications { const val AIRPODS_ATT_CONNECTED = \"att-connected\" }\n"
        "internal fun warmupForFixture(attManager: ATTManagerv2, attSocket: BluetoothSocket, markConnected: () -> Unit) {\n"
        "    val isActive = true\n"
        "    fun isCurrentAttConnection(socket: BluetoothSocket) = BluetoothConnectionManager.attSocket === socket\n"
        "    fun isCurrentConnection() = isCurrentAttConnection(attSocket)\n"
        "    fun broadcastToApp(action: String) { check(action == AirPodsNotifications.AIRPODS_ATT_CONNECTED); markConnected() }\n"
        "    run launch@ {\n"
        f"{warmup_source}\n"
        "    }\n"
        "}\n",
        encoding="utf-8",
    )
    sources += sorted((here / "stubs").glob("*.kt")) + [here / "AttReaderLifecycleRegression.kt", adapter, warmup]
    print_sources(manager, service)
    return sources


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.bluetooth.AttReaderLifecycleRegressionKt", collect_sources,
        rust_bridge="bluetooth/NativeAtt.kt")
