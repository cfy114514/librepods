#!/usr/bin/env python3
"""Exercise extracted popup and BLE scan lifecycle service code with controlled queues."""
from pathlib import Path
import re
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import between, print_sources, render, run


def collect_sources(here, source, args, build):
    service_path = args.service_source or source / 'services/AirPodsService.kt'
    ble_path = args.ble_source or source / 'bluetooth/BLEManager.kt'
    lid_path = args.lid_source or source / 'bluetooth/BleLidState.kt'
    service = service_path.read_text(encoding="utf-8")
    ble = ble_path.read_text(encoding="utf-8")
    current = 'private val bleScanUpdates' in service
    power = 'private fun updateBleScreenPower()' in service
    old_lid_end = '        override fun onEarStateChanged('
    lid_end = old_lid_end if old_lid_end in service else '        override fun onDeviceDisappeared('
    lid = between(service, '        override fun onLidStateChanged(', lid_end)
    timeout = between(ble, '    private fun checkLidStateTimeout()', '    private fun parseProximityMessage(')
    timeout_ms, = re.findall(r'(?m)^        private const val LID_CLOSE_TIMEOUT_MS = ([0-9]+)L$', ble)
    # A platform scan restart must retain or clear the lid exactly as that source did.
    stop = between(ble, '    fun stopScanning()', '    private fun processScanResult(')
    reset_marker = '    internal fun resetLidObservation('
    stop = stop.split(reset_marker, 1)[0]
    scan_retirement, = re.findall(r'(?m)^\s*(synchronized\(lidState\) \{ lidState\.(?:pause|reset)\(\) \})$', stop)
    reset = (between(ble, reset_marker, '    private fun processScanResult(')
             if reset_marker in ble else '')
    replacements = {
        'POPUP': between(service, '    var popupShown = false',
                         '    var islandOpen = false' if '    var islandOpen = false' in service else '    private var islandWindow:'),
        'LID': lid.replace('override fun ', 'fun '),
        'EXPIRY_CALLBACK': '::onLidAdvertisementsExpired' if 'fun onLidAdvertisementsExpired(' in lid else '{}',
        'BLE_EXPIRY': timeout,
        'BLE_RESET': reset,
        'BLE_HISTORY': ('    private val popupLidHistory = me.kavishdevar.librepods.bluetooth.ProcessBleLidHistory.claim(Any())'
                        if 'popupLidHistory.reset(' in reset else ''),
        'BLE_SCAN_RETIREMENT': scan_retirement,
        'LID_TIMEOUT_MS': timeout_ms,
        'SCAN': between(service, '    @Volatile private var bleScanningRequested = false', '    companion object {\n        private val pendingAudioProfiles') if current else '',
        'START': 'updateBleScanning(true)' if current else 'bleManager.startScanning()',
        'PREF': 'updatePopupPreference(sharedPreferences, key)' if 'private fun updatePopupPreference(' in service else '',
        'CLOSE': 'updateBleScanning(false)' if current else '',
        'SCAN_TESTS': 'true' if current else 'false',
        'SCREEN': 'updateBleScreenPower()' if power else '',
        'POWER_TESTS': 'true' if power else 'false',
        'ADAPTER': between(service, '            if (action == BluetoothAdapter.ACTION_STATE_CHANGED) {', '            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)'),
        'ACL': between(service, '                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {',
                       '                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED, BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {'),
        'ACL_CONNECTED': between(service, '                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_UUID -> {',
                                 '\n            }\n        }\n    }\n\n    val externalBroadcastFilter'),
    }
    if current:
        assert any(tracking in service for tracking in (
            'serviceResources.track(Closeable { bleManager.stopScanning() })',
            'serviceResources.track(bleManager)',
        ))
        assert '        updateBleScanning(true)\n    }' in service
        assert '        updateBleScanning(false)\n        serviceResources.close()' in service
        assert '        updatePopupPreference(preferences, key)' in service
    sources = [source / name for name in ('utils/CoalescedWorkSession.kt', 'utils/ConflatedCallbackSession.kt')] + [lid_path]
    content = render((here / 'PopupTriggerRegression.kt.in').read_text(encoding="utf-8"), replacements)
    print_sources(service_path, ble_path, *sources)
    if args.save_generated:
        args.save_generated.parent.mkdir(parents=True, exist_ok=True)
        args.save_generated.write_text(content, encoding="utf-8")
    generated = build / 'PopupTriggerRegression.kt'
    generated.write_text(content, encoding="utf-8")
    return [*sources, generated]


if __name__ == '__main__':
    run(__file__, __doc__, 'regression.PopupTriggerRegressionKt', collect_sources,
        libraries=('kotlinx-coroutines-core*.jar',),
        path_options=(('--service-source', 'Optional production service snapshot'),
                      ('--ble-source', 'Optional production BLE manager snapshot'),
                      ('--lid-source', 'Optional production lid state snapshot'),
                      ('--save-generated', 'Keep the extracted Kotlin source')))
