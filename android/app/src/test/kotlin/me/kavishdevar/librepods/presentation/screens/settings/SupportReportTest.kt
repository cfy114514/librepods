package me.kavishdevar.librepods.presentation.screens.settings

import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.ScanStatus
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.ConnectionHealthSnapshot
import me.kavishdevar.librepods.data.HealthBackgroundPolicy
import me.kavishdevar.librepods.data.HealthControlEvidence
import me.kavishdevar.librepods.data.HealthPlatformEvidence
import me.kavishdevar.librepods.data.HealthRowKind
import me.kavishdevar.librepods.data.HealthServiceState
import me.kavishdevar.librepods.data.HealthStatus
import me.kavishdevar.librepods.repository.LoadStatus
import org.junit.Assert.*
import org.junit.Test

class SupportReportTest {
    private val address = "11:22:33:44:55:66"
    private val snapshot = ConnectionHealthSnapshot(
        address, 123456789L, HealthServiceState.STARTED, 980L,
        control = HealthControlEvidence(true, 900L, 995L)
    )
    private val platform = HealthPlatformEvidence(999L, true, true, true, false)
    private val report = SupportReport(
        37, true, true, true, HealthBackgroundPolicy.UNRESTRICTED, true,
        ScanStatus.LISTENING, LoadStatus.READY, emptyList()
    )

    @Test fun allowlistedReportCarriesEvidenceWithoutDeviceStringsAddressesOrExactTimes() {
        val metadata = AppleMetadata(
            model = AirPodsModel.AIRPODS_PRO_3,
            name = "Private user\ncontrol=spoofed",
            modelName = "Private accessory",
            modelNumber = "Private model identifier",
            manufacturer = "Private manufacturer",
            serialNumber = "Private serial number",
            leftSerialNumber = "Private left",
            rightSerialNumber = "Private right",
            version3 = "Private firmware"
        )
        val device = supportDevice(metadata, ConnectionState.CONNECTED, address, snapshot, platform, 1000)
        val checked = report.copy(devices = listOf(device))
        val text = checked.text()
        assertEquals(SupportAdvice.RECEIVING, checked.advice)
        assertTrue(text.contains("model=AIRPODS_PRO_3"))
        assertTrue(text.contains("control=RECEIVING_DATA"))
        assertTrue(text.contains("media=UNKNOWN"))
        assertTrue(text.contains("calls=UNKNOWN"))
        for (value in listOf("Private", "spoofed", address, "123456789", "lastPacketAt", "observedAt")) {
            assertFalse(text.contains(value))
        }
    }

    @Test fun aReplacedPairCannotSupplyEvidence() {
        val device = supportDevice(AppleMetadata(), ConnectionState.DISCONNECTED, "22:33:44:55:66:77", snapshot, platform, 1000)
        assertEquals(HealthStatus.UNKNOWN, device.rows[HealthRowKind.CONTROL])
        assertEquals(SupportAdvice.RECONNECT, report.copy(devices = listOf(device)).advice)
    }

    @Test fun aReconnectingControlLinkExportsOnlyAnAllowlistedFlagAndCannotOverridePermissionAdvice() {
        val repeated = snapshot.copy(repeatedSince = mapOf(HealthRowKind.CONTROL to 678L))
        fun sample(snapshot: ConnectionHealthSnapshot) = supportDevice(
            AppleMetadata(), ConnectionState.CONNECTED, address, snapshot, platform, 1000
        )
        val before = report.copy(devices = listOf(sample(snapshot)))
        val after = report.copy(devices = listOf(sample(repeated)))
        assertEquals(SupportAdvice.REPEATED, after.advice)
        assertEquals(SupportAdvice.PERMISSION, after.copy(connect = false).advice)
        assertEquals(SupportAdvice.BLUETOOTH, after.copy(enabled = false).advice)
        assertEquals(before.text(), after.text().replace("control.repeated_reconnects=true\n", ""))
        assertFalse("678" in after.text().substringAfter("[device 1]"))
        assertTrue("control.repeated_reconnects=true" in after.text())
    }

    @Test fun adviceWorksEvenWhenServiceAndDevicesAreAbsent() {
        assertEquals(SupportAdvice.PAIR, report.advice)
        val stopped = report.copy(service = false, scanner = null)
        assertEquals(SupportAdvice.START_SERVICE, stopped.advice)
        assertEquals(SupportAdvice.STORAGE, stopped.copy(storage = LoadStatus.FAILED).advice)
        assertEquals(SupportAdvice.BLUETOOTH, stopped.copy(enabled = false).advice)
        assertEquals(SupportAdvice.PERMISSION, stopped.copy(connect = false).advice)
        assertEquals(SupportAdvice.PERMISSION, stopped.copy(scan = false).advice)
        assertTrue(stopped.copy(enabled = null).text().contains("bluetooth.enabled=unknown"))
    }
}
