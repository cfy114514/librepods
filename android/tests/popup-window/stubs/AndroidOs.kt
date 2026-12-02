package android.os
interface Parcelable
object Build {
    object VERSION { var SDK_INT = 35 }
    object VERSION_CODES { const val TIRAMISU = 33 }
}
class Looper {
    companion object {
        private val main = Looper()
        private var onMain = true
        fun getMainLooper() = main
        fun myLooper(): Looper? = if (onMain) main else null
        fun background(action: () -> Unit) {
            val wasMain = onMain
            onMain = false
            try { action() } finally { onMain = wasMain }
        }
    }
}
class Handler(val looper: Looper) {
    fun post(action: () -> Unit): Boolean = postDelayed(Runnable(action), 0)
    fun postDelayed(runnable: Runnable, delay: Long): Boolean {
        if (rejectPosts) return false
        pending.add(runnable to (now + delay))
        return true
    }
    fun removeCallbacks(runnable: Runnable) { pending.removeAll { it.first === runnable } }
    companion object {
        var now = 0L
        var rejectPosts = false
        val pending = mutableListOf<Pair<Runnable, Long>>()
        fun advanceBy(delta: Long) {
            now += delta
            val due = pending.filter { it.second <= now }
            pending.removeAll(due.toSet())
            due.forEach { it.first.run() }
        }
        fun reset() { now = 0L; rejectPosts = false; pending.clear() }
    }
}
