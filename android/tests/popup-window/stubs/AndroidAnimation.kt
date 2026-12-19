package android.view

class ViewPropertyAnimator(private val view: View) {
    private var endY = view.translationY
    private var endAction: (() -> Unit)? = null
    fun translationY(value: Float) = apply { endY = value }
    fun setDuration(duration: Long) = this
    fun setInterpolator(interpolator: Any?) = this
    fun withEndAction(action: (() -> Unit)?) = apply { endAction = action }
    fun start() {
        if (rejectStart) error("Animation start failed")
        running.removeAll { it.view === view }
        running.add(Animation(view, endY, endAction))
        endAction = null
    }
    fun cancel() {
        running.removeAll { it.view === view }
        endAction = null
    }
    class Animation(val view: View, private val endY: Float, private val endAction: (() -> Unit)?) {
        fun finish() {
            if (!running.remove(this)) return
            view.translationY = endY
            endAction?.invoke()
        }
    }
    companion object {
        var rejectStart = false
        val running = linkedSetOf<Animation>()
        fun finishAll() { running.toList().forEach { it.finish() } }
        fun reset() { running.clear(); rejectStart = false }
    }
}
