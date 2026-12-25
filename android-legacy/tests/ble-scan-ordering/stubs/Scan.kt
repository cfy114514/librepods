package android.bluetooth.le
import android.bluetooth.BluetoothDevice
open class ScanCallback {
    open fun onScanResult(callbackType: Int, result: ScanResult) {}
    open fun onBatchScanResults(results: List<ScanResult>) {}
    open fun onScanFailed(errorCode: Int) {}
}
class ScanRecord(private val data: ByteArray) { fun getManufacturerSpecificData(id: Int): ByteArray? = if (id == 76) data else null }
class ScanResult(val device: BluetoothDevice, val scanRecord: ScanRecord?, val timestampNanos: Long)
class BluetoothLeScanner {
    @Volatile var callback: ScanCallback? = null
    var settings: ScanSettings? = null
    var starts = 0
    var stops = 0
    var onStart: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null
    fun startScan(filters: List<ScanFilter>, settings: ScanSettings, callback: ScanCallback?) {
        synchronized(this) {
            starts++
            this.settings = settings
            this.callback = callback
        }
        onStart?.invoke()
    }
    fun stopScan(callback: ScanCallback) {
        synchronized(this) { stops++ }
        onStop?.invoke()
        synchronized(this) { if (this.callback === callback) this.callback = null }
    }
}
class ScanFilter { class Builder {
    fun setManufacturerData(id: Int, data: ByteArray, mask: ByteArray) = this
    fun build() = ScanFilter()
} }
class ScanSettings(val mode: Int, val delayMs: Long) {
    companion object { const val SCAN_MODE_LOW_POWER=0; const val SCAN_MODE_LOW_LATENCY=2; const val MATCH_MODE_AGGRESSIVE=1; const val CALLBACK_TYPE_ALL_MATCHES=1; const val MATCH_NUM_MAX_ADVERTISEMENT=3 }
    class Builder {
        private var mode = -1
        private var delayMs = -1L
        fun setScanMode(value: Int) = apply { mode = value }
        fun setMatchMode(value: Int) = this
        fun setCallbackType(value: Int) = this
        fun setNumOfMatches(value: Int) = this
        fun setReportDelay(value: Long) = apply { delayMs = value }
        fun build() = ScanSettings(mode, delayMs)
    }
}
