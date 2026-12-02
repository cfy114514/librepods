#!/usr/bin/env python3
"""Exercise the island service admission and its shared overlay lifecycle."""
from pathlib import Path
import sys

here = Path(__file__).resolve().parent
popup = here.parent / "popup-window"
sys.path[:0] = [str(here.parent), str(popup)]
from regression_jvm import between, print_sources, render, run
from overlay_sources import overlay_dependencies, platform_sources, resource_source


def collect_sources(here, source, args, build):
    island_path = args.island_source or source / "presentation/overlays/IslandWindow.kt"
    service_path = source / "services/AirPodsService.kt"
    island = island_path.read_text(encoding="utf-8")
    service = service_path.read_text(encoding="utf-8")
    close = "    fun close() = window.close"
    if island.count(close) != 1 or not island.rstrip().endswith("\n}"):
        raise ValueError("Expected the final IslandWindow close declarations")
    replacements = {
        "CLASS": between(island, "class IslandWindow(", "    private val views ="),
        "WINDOW": between(island, "    private val window:", "    val isVisible:"),
        "SHOW": between(island, "    fun show(", "    private fun setConnectionStatus("),
        "CLOSE": island[island.index(close):].rstrip()[:-1].rstrip(),
        "SERVICE": between(service, "    private fun launchOverlay(", "    @OptIn(ExperimentalMaterial3Api::class)\n    fun startMainActivity()"),
        "ACL": between(service, "                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {",
                       "                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED, BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {"),
    }
    content = render((here / "IslandReceiverRegression.kt.in").read_text(encoding="utf-8"), replacements)
    if args.save_generated:
        args.save_generated.parent.mkdir(parents=True, exist_ok=True)
        args.save_generated.write_text(content, encoding="utf-8")
    generated = build / "IslandReceiverRegression.kt"
    generated.write_text(content, encoding="utf-8")
    production = overlay_dependencies(source)
    print_sources(island_path, service_path, *production)
    sources = [*production, *platform_sources(popup), generated]
    return [*sources, resource_source(build, sources)]


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.presentation.overlays.IslandReceiverRegressionKt", collect_sources,
        path_options=(("--island-source", "Optional snapshot of IslandWindow wiring"),
                      ("--save-generated", "Keep the extracted Kotlin source")))
