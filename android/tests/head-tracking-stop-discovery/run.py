#!/usr/bin/env python3
"""Compile current head-tracking service methods with JVM substitutes; no Gradle or downloads."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import between, print_sources, render, replace_once, run


def collect_sources(here, source, args, build):
    service_path = source / "services/AirPodsService.kt"
    aacp_path = source / "bluetooth/AACPManager.kt"
    identity_path = source / "data/BatteryHistory.kt"
    service, aacp, identity = (path.read_text() for path in (service_path, aacp_path, identity_path))

    # Unique, complete declaration boundaries avoid counting braces in Kotlin strings/comments.
    request = between(service, "    private data class HeadTrackingRequest(", "    @Volatile private var appliedHeadTrackingRequest:")
    request = replace_once(request, "private data class HeadTrackingRequest", "data class HeadTrackingRequest")
    enqueue = between(service, "    private fun enqueueHeadTrackingCommand(", "    private fun headTrackingRequestCurrent(")
    guard = between(service, "    private fun headTrackingRequestCurrent(", "    private fun writeHeadTrackingRequest(")
    write = between(service, "    private fun writeHeadTrackingRequest(", '    @SuppressLint("MissingPermission")\n    fun reconnectFromSavedMac()')
    discovery = between(service, "            override fun onHeadTrackingServiceDiscovered()", "            override fun onProximityKeysReceived(")
    # Only visibility/override modifiers change; the service method bodies are unmodified.
    enqueue = replace_once(enqueue, "private fun enqueueHeadTrackingCommand", "fun enqueueHeadTrackingCommand")
    guard = replace_once(guard, "private fun headTrackingRequestCurrent", "fun headTrackingRequestCurrent")
    discovery = replace_once(discovery, "override fun", "fun")
    admission = between(aacp, "        val current = { isCurrentDeviceSession(generation) && canReceive() }",
                        "        if (!hasExpectedHeader(packet))")
    receive = between(aacp, "                Opcodes.HEADTRACKING -> {", "                Opcodes.PROXIMITY_KEYS_RSP ->")
    receive = replace_once(receive, "                Opcodes.HEADTRACKING -> {", "")
    if not receive.endswith("}"):
        raise ValueError("HEADTRACKING branch has no closing brace")
    receive = receive[:-1].rstrip()
    header = between(aacp, "        private val HEADER_BYTES =", "        data class ControlCommandStatus(")
    data_packet = between(aacp, "    fun createDataPacket(", "    fun createControlCommandPacket(")
    packets = between(aacp, "    fun createStartHeadTrackingPacket()", "    fun sendStopHeadTracking()")
    packets += "\n" + between(aacp, "    fun createStopHeadTrackingPacket()", "    fun sendRename(")
    identity = between(identity, "internal fun batteryHistoryIdentity(", "internal fun canRecordBleBattery(")
    substitutions = {"REQUEST": request, "ENQUEUE": enqueue, "GUARD": guard, "WRITE": write,
                     "DISCOVERY": discovery, "RECEIVE": admission + "\n" + receive, "HEADER": header,
                     "DATA_PACKET": data_packet, "PACKETS": packets, "IDENTITY": identity}
    sources = [source / path for path in (
        "services/HeadTrackingSession.kt", "services/HeadTrackingStartup.kt", "utils/KeyedWorkSession.kt",
        "bluetooth/RtBuddyHeadTracking.kt", "bluetooth/HeadTrackingMotion.kt", "utils/HeadOrientation.kt")]
    print_sources(service_path, aacp_path, identity_path, *sources)
    templates = sorted(here.glob("*.kt.in"))
    if len(templates) != 4:
        raise ValueError("Expected four JVM harness templates")
    for template in templates:
        content = template.read_text()
        values = {key: value for key, value in substitutions.items() if f"@@{key}@@" in content}
        generated = build / template.name.removesuffix(".in")
        generated.write_text(render(content, values))
        sources.append(generated)
    return sources


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.services.HeadTrackingStopDiscoveryRegressionKt", collect_sources,
        libraries=("kotlinx-coroutines-core-jvm-*.jar",), rust_bridge="bluetooth/RtBuddyHeadTracking.kt")
