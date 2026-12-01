package android.graphics

data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Records framework drawing calls and their exact float bits without loading Android. */
class Path {
    val commands = mutableListOf<Pair<String, List<Int>>>()
    private fun record(name: String, vararg values: Float) {
        commands.add(name to values.map(Float::toRawBits))
    }

    fun moveTo(x: Float, y: Float) = record("move", x, y)
    fun lineTo(x: Float, y: Float) = record("line", x, y)
    fun quadTo(cx: Float, cy: Float, x: Float, y: Float) = record("quad", cx, cy, x, y)
    fun arcTo(l: Float, t: Float, r: Float, b: Float, start: Float, sweep: Float, move: Boolean) =
        record(if (move) "move/arc" else "arc", l, t, r, b, start, sweep)
    fun close() = record("close")

    fun asAndroidPath() = this
    fun quadraticTo(cx: Float, cy: Float, x: Float, y: Float) = quadTo(cx, cy, x, y)
    fun arcTo(rect: Rect, start: Float, sweep: Float, move: Boolean) =
        arcTo(rect.left, rect.top, rect.right, rect.bottom, start, sweep, move)
}
