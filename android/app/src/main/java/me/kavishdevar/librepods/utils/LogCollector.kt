/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.utils

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class LogCollector(private val context: Context) {
    private class Collection(var process: Process? = null)

    private val collectionLock = Any()
    @Volatile private var activeCollection: Collection? = null

    suspend fun openXposedSettings() =
        executeRootCommand("am broadcast -a android.telephony.action.SECRET_CODE -d android_secret_code://5776733 android")

    suspend fun prepareCollection() {
        executeRootCommand("logcat -c")
        addLogMarker { "<LogCollector:Start> [$it] Beginning connection test" }
        executeRootCommand("killall com.android.bluetooth")
    }

    suspend fun markManualStop() = addLogMarker { "<LogCollector:Custom:Manual stop requested by user> [$it]" }

    private suspend fun packageUid(packageName: String): String? = executeRootCommand(
        "dumpsys package $packageName | grep -m 1 \"uid=\" | sed -E 's/.*uid=([0-9]+).*/\\1/'"
    ).trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) }

    suspend fun startLogCollection(fileName: String, connectionDetected: () -> Unit): File = withContext(Dispatchers.IO) {
        val session = synchronized(collectionLock) {
            check(activeCollection == null) { "Log collection is already running" }
            Collection().also { activeCollection = it }
        }
        try {
            val bluetoothUid = packageUid("com.android.bluetooth") ?: packageUid("com.google.android.bluetooth")
            val uidFilter = listOfNotNull(bluetoothUid, packageUid("me.kavishdevar.librepods")).joinToString(",")
            val command = if (uidFilter.isEmpty()) "logcat -v threadtime" else "logcat --uid=$uidFilter -v threadtime"
            val logsDir = File(context.filesDir, "logs")
            check(logsDir.isDirectory || logsDir.mkdirs()) { "Cannot create log directory" }
            // A stopped reader may still be finishing as a new session starts.
            val file = File.createTempFile(fileName.removeSuffix(".txt") + "_", ".txt", logsDir)
            file.bufferedWriter().use { output ->
                if (activeCollection === session) {
                    withRootProcess(command) { process ->
                        synchronized(collectionLock) {
                            if (activeCollection === session) session.process = process
                            else process.destroy()
                        }
                        try {
                            process.inputStream.bufferedReader().use { reader ->
                                streamDiagnosticLog(reader, output, { activeCollection === session }, connectionDetected)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            currentCoroutineContext().ensureActive()
                            if (activeCollection === session) output.append("Error collecting logs: ${error.message}\n")
                        }
                    }
                }
            }
            file
        } finally {
            synchronized(collectionLock) {
                if (activeCollection === session) activeCollection = null
            }
        }
    }

    fun stopLogCollection() {
        val process = synchronized(collectionLock) {
            activeCollection.also { activeCollection = null }?.process
        }
        process?.destroy()
    }

    private suspend fun addLogMarker(marker: (String) -> String) = withContext(Dispatchers.IO) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        executeRootCommand("log -t AirPodsService \"${marker(timestamp)}\"")
    }

    private suspend fun executeRootCommand(command: String): String = withContext(Dispatchers.IO) {
        try {
            withRootProcess(command, timeoutMillis = 15_000) { it.inputStream.bufferedReader().use { reader -> reader.readText() } }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            error.printStackTrace()
            ""
        }
    }

    private inline fun <T> CoroutineScope.withRootProcess(
        command: String, timeoutMillis: Long? = null, read: (Process) -> T
    ): T {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        // Closing the process unblocks a pipe read on timeout or coroutine cancellation.
        return try {
            val closer = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
                try {
                    if (timeoutMillis == null) awaitCancellation() else delay(timeoutMillis)
                } finally {
                    process.destroy()
                }
            }
            try { read(process) } finally { closer.cancel() }
        } finally {
            process.destroy()
        }
    }
}
