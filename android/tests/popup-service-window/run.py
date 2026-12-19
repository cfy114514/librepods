#!/usr/bin/env python3
"""Replay the service's lid callbacks through the real bottom popup window on the JVM."""
from pathlib import Path
import re
import sys

parent = Path(__file__).resolve().parents[1]
window_tests = parent / "popup-window"
sys.path[:0] = [str(parent), str(window_tests)]
from overlay_sources import overlay_dependencies, platform_sources, resource_source
from regression_jvm import between, print_sources, render, run


def collect_sources(here, source, args, build):
    service_path = source / "services/AirPodsService.kt"
    ble_path = args.ble_source or source / "bluetooth/BLEManager.kt"
    activity_path = source / "MainActivity.kt"
    service = service_path.read_text(encoding="utf-8")
    ble = ble_path.read_text(encoding="utf-8")
    activity = activity_path.read_text(encoding="utf-8")
    timeout, = re.findall(r"(?m)^        private const val LID_CLOSE_TIMEOUT_MS = (\d+)L$", ble)
    substitutions = {
        "SERVICE_FIELDS": between(service, "    var popupShown = false", "    private fun updatePopupPreference("),
        "SERVICE_POPUP": between(service, "    private fun resetPopupLid(", "    private fun launchOverlay("),
        "SERVICE_LID": between(service, "        override fun onLidStateChanged(", "        override fun onDeviceDisappeared(")
        .replace("override fun ", "fun "),
        "LID_REDUCE": between(ble, "                val popupPeer =", "\n            }\n\n            if (!isCurrent()) return"),
        "LID_CALLBACK": between(ble, "                if (lidChanged && isCurrent()) {", "\n\n                if (previousStatus != null)"),
        "BLE_RESET": between(ble, "    internal fun resetLidObservation(", "    internal fun classicConnected("),
        "BLE_EXPIRY": between(ble, "    private fun checkLidStateTimeout()", "    private fun parseProximityMessage("),
        "LID_TIMEOUT_MS": timeout,
        "ACTIVITY_OBSERVER": between(activity, "        val observer = object : DefaultLifecycleObserver {",
                                     "        lifecycleOwner.lifecycle.addObserver(observer)"),
    }
    generated = build / "PopupServiceWindowRegression.kt"
    generated.write_text(render((here / "PopupServiceWindowRegression.kt.in").read_text(encoding="utf-8"),
                                substitutions), encoding="utf-8")
    production = [source / "presentation/overlays/PopupWindow.kt", source / "data/AirPods.kt",
                  source / "bluetooth/BleLidState.kt", source / "bluetooth/NativeBleStatus.kt",
                  *overlay_dependencies(source)]
    print_sources(service_path, ble_path, activity_path, *production)
    sources = [*production, *platform_sources(window_tests), generated]
    return [*sources, resource_source(build, sources)]


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.presentation.overlays.PopupServiceWindowRegressionKt",
        collect_sources, path_options=(("--ble-source", "Optional BLE source snapshot for a failure control"),))
