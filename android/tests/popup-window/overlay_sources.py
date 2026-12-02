"""Production overlay inputs and platform surfaces shared by the two window tests."""
import re


def overlay_dependencies(source):
    return [source / name for name in (
        "presentation/overlays/OverlayContent.kt", "data/AirPodsStatusUpdates.kt",
        "data/Packets.kt", "data/BatteryHistory.kt", "bluetooth/NativeAacp.kt",
    )]


def platform_sources(here):
    return sorted((here / "stubs").glob("*.kt"))


def resource_source(build, sources):
    resources = sorted(set(re.findall(r"\bR\.(\w+)\.(\w+)", "\n".join(
        path.read_text(encoding="utf-8") for path in sources
    ))))
    groups = sorted({group for group, _ in resources})
    source = build / "R.kt"
    source.write_text("package me.kavishdevar.librepods\nobject R {\n" + "\n".join(
        f"object {group} {{\n" + "\n".join(
            f"const val {name} = {index}" for index, (kind, name) in enumerate(resources, 1) if kind == group
        ) + "\n}" for group in groups
    ) + "\n}\n", encoding="utf-8")
    return source
