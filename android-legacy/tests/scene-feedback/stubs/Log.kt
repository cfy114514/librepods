package android.util

object Log {
    private val capturedDiagnostics = ThreadLocal<MutableList<String>>()

    fun recordDiagnostics(block: () -> Unit): List<String> {
        val captured = mutableListOf<String>()
        capturedDiagnostics.set(captured)
        try {
            block()
            return captured
        } finally {
            capturedDiagnostics.remove()
        }
    }

    private fun diagnostic(message: String): Int {
        capturedDiagnostics.get()?.add(message)
        return 0
    }

    fun d(tag: String, message: String): Int = 0
    fun w(tag: String, message: String): Int = diagnostic(message)
    fun w(tag: String, message: String, cause: Throwable): Int = diagnostic("$message: ${cause.message}")
    fun e(tag: String, message: String): Int = diagnostic(message)
    fun e(tag: String, message: String, cause: Throwable): Int = diagnostic("$message: ${cause.message}")
}
