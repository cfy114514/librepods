package me.kavishdevar.librepods.repository

import android.content.Context
import android.os.Environment
import java.io.File
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import me.kavishdevar.librepods.core.data.recording.Recording

class RecordingRepository internal constructor(private val recordingsDir: File) {
    constructor(context: Context) : this(
        context.getExternalFilesDir(Environment.DIRECTORY_RECORDINGS) ?: File(context.filesDir, "Recordings")
    )

    fun createRecording(): Recording {
        val now = Clock.System.now()
        val uuid = Uuid.random()
        return Recording(uuid, File(recordingsDir, "${uuid}_${now.toEpochMilliseconds()}.wav"), now)
    }

    fun recordings(): List<Recording> {
        return try {
            recordingsDir.listFiles().orEmpty().mapNotNull { file ->
                if (!file.isFile || file.extension != "wav" || file.length() <= 44L) return@mapNotNull null
                val name = file.nameWithoutExtension
                val uuid = Uuid.parseOrNull(name.substringBefore('_')) ?: return@mapNotNull null
                val time = name.substringAfter('_', "").toLongOrNull()?.takeIf { it > 0 } ?: file.lastModified()
                Recording(uuid, file, Instant.fromEpochMilliseconds(time))
            }.sortedByDescending { it.createdAt }
        } catch (_: SecurityException) {
            emptyList()
        }
    }
}
