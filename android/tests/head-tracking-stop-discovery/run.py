#!/usr/bin/env python3
"""Compile current head-tracking service methods with JVM substitutes; no Gradle or downloads."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import between, print_sources, render, replace_once, run
from regression_sources import battery_identity_source, virtual_time_sources


def collect_sources(here, source, args, build):
    service_path = source / "services/AirPodsService.kt"
    aacp_path = source / "bluetooth/AACPManager.kt"
    identity_path = source / "data/BatteryHistory.kt"
    service, aacp = service_path.read_text(encoding="utf-8"), aacp_path.read_text(encoding="utf-8")

    # Unique, complete declaration boundaries avoid counting braces in Kotlin strings/comments.
    request = between(service, "    private data class HeadTrackingRequest(", "    private val headTrackingBindingLock")
    request = replace_once(request, "private data class HeadTrackingRequest", "data class HeadTrackingRequest")
    enqueue = between(service, "    private fun hasAppliedHeadTracking(", "    private fun headTrackingRequestCurrent(")
    guard = between(service, "    private fun headTrackingRequestCurrent(", "    private fun writeHeadTrackingRequest(")
    peer = between(service, "    private fun selectedPeer()", "    fun startHeadTracking()")
    write = between(service, "    private fun writeHeadTrackingRequest(", '    @SuppressLint("MissingPermission")\n    fun reconnectFromSavedMac()')
    discovery = between(service, "            override fun onHeadTrackingServiceDiscovered()", "            override fun onProximityKeysReceived(")
    # Only visibility/override modifiers change; the service method bodies are unmodified.
    enqueue = replace_once(enqueue, "private fun enqueueHeadTrackingCommand", "fun enqueueHeadTrackingCommand")
    guard = replace_once(guard, "private fun headTrackingRequestCurrent", "fun headTrackingRequestCurrent")
    discovery = replace_once(discovery, "override fun", "fun")
    # The production packet parser may wrap the dispatch body in a try block.
    # The harness only needs the session admission guard, so stop before that
    # wrapper instead of copying an unmatched try into the generated substitute.
    admission_start = "        val current = { isCurrentDeviceSession(generation) && canReceive() }\n"
    admission_start += "        fun receiver() = if (current()) callback else null"
    admission_start_index = aacp.index(admission_start)
    wrapper_index = aacp.find("        try {", admission_start_index + len(admission_start))
    if wrapper_index >= 0:
        admission = aacp[admission_start_index:wrapper_index].rstrip()
    else:
        admission_end = next(marker for marker in (
            "        val decodedBattery = if (packet.size",
            "        val frame = NativeAacp.inspectFrame(packet)",
            "        val opcode = NativeAacp.receivedOpcode(packet)",
            "        if (!hasExpectedHeader(packet))",
        ) if marker in aacp)
        admission = between(aacp, admission_start, admission_end)
    receive_end = ("    internal fun sendStartupRequest(" if "    internal fun sendStartupRequest(" in aacp
                   else "    fun sendNotificationRequest(")
    receive = between(aacp, "    private fun receiveHeadTracking(", receive_end)
    header = between(aacp, "        private val HEADER_BYTES =", "        data class ControlCommandStatus(")
    data_packet = between(aacp, "    fun createDataPacket(", "    fun createControlCommandPacket(") if "    fun createDataPacket(" in aacp else ""
    if "    fun createStartHeadTrackingPacket()" not in aacp:
        packets = between(aacp, "    internal fun createFramedHeadTrackingPacket(", "    internal fun createFramedRenamePacket(")
    elif "    fun sendStopHeadTracking()" in aacp:
        packets = between(aacp, "    fun createStartHeadTrackingPacket()", "    fun sendStopHeadTracking()")
        packets += "\n" + between(aacp, "    fun createStopHeadTrackingPacket()", "    fun sendRename(")
    else:
        packets = between(aacp, "    fun createStartHeadTrackingPacket()", "    fun createRenamePacket(")
    substitutions = {"REQUEST": request, "ENQUEUE": enqueue, "GUARD": peer + "\n" + guard, "WRITE": write,
                     "DISCOVERY": discovery, "ADMISSION": admission, "RECEIVE": receive, "HEADER": header,
                     "DATA_PACKET": data_packet, "PACKETS": packets}
    sources = [source / path for path in (
        "services/HeadTrackingSession.kt", "services/HeadTrackingStartup.kt", "utils/KeyedWorkSession.kt",
        "bluetooth/RtBuddyHeadTracking.kt", "bluetooth/HeadTrackingMotion.kt", "utils/HeadOrientation.kt")]
    sources.extend(virtual_time_sources(here))
    print_sources(service_path, aacp_path, identity_path, *sources)
    sources.append(battery_identity_source(identity_path, build))
    templates = sorted(here.glob("*.kt.in"))
    if len(templates) != 2:
        raise ValueError("Expected two JVM harness templates")
    for template in templates:
        content = template.read_text(encoding="utf-8")
        values = {key: value for key, value in substitutions.items() if f"@@{key}@@" in content}
        generated = build / template.name.removesuffix(".in")
        generated.write_text(render(content, values), encoding="utf-8")
        sources.append(generated)
    return sources


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.services.HeadTrackingStopDiscoveryRegressionKt", collect_sources,
        libraries=("kotlinx-coroutines-core-jvm-*.jar",), rust_bridge="bluetooth/RtBuddyHeadTracking.kt")
