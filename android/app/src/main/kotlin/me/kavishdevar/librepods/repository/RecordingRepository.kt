package me.kavishdevar.librepods.repository

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.audio.WAV_HEADER_BYTES
import me.kavishdevar.librepods.audio.recordingDurationMs
import me.kavishdevar.librepods.core.data.recording.Recording

internal class SavedRecording(
    val uuid: Uuid,
    val file: File,
    val createdAt: Instant,
    val sizeBytes: Long,
) {
    // A finalized take is immutable. Open only visible files, once per listing.
    private val duration = lazy { recordingDurationMs(file, sizeBytes) }
    suspend fun durationMs(): Long? =
        if (duration.isInitialized()) duration.value else withContext(Dispatchers.IO) { duration.value }
}

class RecordingRepository internal constructor(private val recordingsDir: File) {
    constructor(context: Context) : this(
        context.getExternalFilesDir(Environment.DIRECTORY_RECORDINGS) ?: File(context.filesDir, "Recordings")
    )

    fun createRecording(): Recording {
        val now = Clock.System.now()
        val uuid = Uuid.random()
        return Recording(uuid, File(recordingsDir, "${uuid}_${now.toEpochMilliseconds()}.wav"), now)
    }

    internal fun recordings(): List<SavedRecording> {
        val files = try {
            recordingsDir.listFiles().orEmpty()
        } catch (_: SecurityException) {
            return emptyList()
        }
        return files.mapNotNull { file ->
            if (file.extension != "wav") return@mapNotNull null
            val name = file.nameWithoutExtension
            val uuid = Uuid.parseOrNull(name.substringBefore('_')) ?: return@mapNotNull null
            val attributes = try {
                Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (_: IOException) {
                return@mapNotNull null
            } catch (_: SecurityException) {
                return@mapNotNull null
            }
            if (!attributes.isRegularFile || attributes.size() <= WAV_HEADER_BYTES) return@mapNotNull null
            val time = name.substringAfter('_', "").toLongOrNull()?.takeIf { it > 0 }
                ?: attributes.lastModifiedTime().toMillis()
            SavedRecording(uuid, file, Instant.fromEpochMilliseconds(time), attributes.size())
        }.sortedByDescending { it.createdAt }
    }
}
