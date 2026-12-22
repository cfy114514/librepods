package me.kavishdevar.librepods.core.devices

/** Main-thread state. Request identity distinguishes two calls even on the same Bluetooth socket. */
class CallGestures<T>(private val start: (Request<T>) -> Unit, private val stop: (T) -> Unit) {
    class Request<T> internal constructor(val owner: T, val session: Long)
    var ringing = false
        private set
    private var current: Request<T>? = null

    fun setRinging(value: Boolean) {
        ringing = value
        if (!value) clear()
    }

    fun reconcile(candidates: List<Pair<T, Long>>) {
        if (!ringing) return
        val candidate = candidates.singleOrNull()
        val previous = current
        if (candidate != null && previous != null &&
            previous.owner == candidate.first && previous.session == candidate.second) return
        clear()
        if (candidate != null) {
            val next = Request(candidate.first, candidate.second)
            current = next
            start(next)
        }
    }

    fun consume(request: Request<T>): Boolean {
        if (!ringing || request !== current) return false
        setRinging(false)
        return true
    }

    private fun clear() {
        val old = current ?: return
        current = null
        stop(old.owner)
    }
}
