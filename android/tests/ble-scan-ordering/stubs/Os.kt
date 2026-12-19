package android.os

object SystemClock {
    var now: Long = 0
    fun elapsedRealtime() = now
    fun elapsedRealtimeNanos() = now * 1_000_000
}
class Looper { companion object { fun getMainLooper() = Looper() } }
class Handler(looper: Looper) {
    companion object {
        private val pending = mutableListOf<Runnable>()
        val pendingCount get() = synchronized(pending) { pending.size }
        fun runPending() {
            val dispatched = synchronized(pending) { pending.toList().also { pending.clear() } }
            dispatched.forEach { it.run() }
        }
    }
    fun postDelayed(task: Runnable, millis: Long): Boolean = synchronized(pending) { pending.add(task) }
    fun removeCallbacks(task: Runnable) { synchronized(pending) { pending.removeAll { it === task } } }
}
