package me.kavishdevar.librepods.core.devices

import me.kavishdevar.librepods.core.data.apple.HeadGestures

/** Main-thread state. Request identity distinguishes two calls even on the same Bluetooth socket. */
class CallGestures<T>(private val start: (Request<T>) -> Unit, private val stop: (T) -> Unit) {
    data class Target<T>(val owner: T, val session: Long, val gestures: HeadGestures)
    class Request<T> internal constructor(val target: Target<T>)

    var ringing = false
        private set
    private var current: Request<T>? = null

    fun setRinging(value: Boolean) {
        ringing = value
        if (!value) clear()
    }

    fun reconcile(candidates: List<Target<T>>) {
        if (!ringing) return
        val candidate = candidates.singleOrNull { it.gestures.enabled }
        if (current?.target == candidate) return
        clear()
        if (candidate != null) {
            val next = Request(candidate)
            current = next
            start(next)
        }
    }

    fun consume(request: Request<T>, answer: Boolean): Boolean {
        if (!ringing || request !== current || !request.target.gestures.allows(answer)) return false
        setRinging(false)
        return true
    }

    private fun clear() {
        val old = current ?: return
        current = null
        stop(old.target.owner)
    }
}
