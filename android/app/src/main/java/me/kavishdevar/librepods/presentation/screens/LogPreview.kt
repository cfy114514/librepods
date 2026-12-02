package me.kavishdevar.librepods.presentation.screens

import java.io.File
import java.io.RandomAccessFile

internal data class LogPreview(
    val lines: List<String> = emptyList(),
    val isTruncated: Boolean = false
)

// The full log remains on disk for saving and sharing. Bound both the amount read
// and the size of individual text layouts, even for logs with very long lines.
internal fun readLogPreview(file: File): LogPreview {
    val maxBytes = 256 * 1024

    return RandomAccessFile(file, "r").use { input ->
        val length = input.length()
        val start = (length - maxBytes).coerceAtLeast(0)
        val startsAtLineBoundary = if (start == 0L) {
            true
        } else {
            input.seek(start - 1)
            input.read() == '\n'.code
        }
        input.seek(start)
        val bytes = ByteArray((length - start).toInt())
        input.readFully(bytes)
        val text = bytes.toString(Charsets.UTF_8)
        val ranges = NativeLogPreview.selectRanges(text, startsAtLineBoundary, start > 0)
        val lines = List((ranges.size - 1) / 3) { index ->
            val at = 1 + index * 3
            val line = text.substring(ranges[at], ranges[at + 1])
            if (ranges[at + 2] != 0) line + "…" else line
        }
        LogPreview(lines, ranges[0] != 0)
    }
}

private object NativeLogPreview {
    init { System.loadLibrary("librepods_core") }

    /** Preview truncation flag followed by (start, end, clipped) for each retained UTF-16 line. */
    external fun selectRanges(text: String, startsAtLineBoundary: Boolean, truncatedPrefix: Boolean): IntArray
}
