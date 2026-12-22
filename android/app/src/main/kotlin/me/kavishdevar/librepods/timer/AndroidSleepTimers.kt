package me.kavishdevar.librepods.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.util.AtomicFile
import android.util.Log
import androidx.core.util.writeBytes
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.services.startAccessoryService
import me.kavishdevar.librepods.utils.SleepTimerRecord
import me.kavishdevar.librepods.utils.TimerClock
import org.json.JSONObject

internal class TimerFile(file: File) : TimerStorage {
    private val data = AtomicFile(file)

    override fun load(): List<SleepTimerRecord> {
        val contents = try {
            data.readFully().decodeToString()
        } catch (_: FileNotFoundException) {
            return emptyList()
        }
        // A malformed row for one device must not affect the other devices.
        return contents.lineSequence().filter(String::isNotBlank).mapNotNull { line ->
            runCatching {
                val row = JSONObject(line)
                SleepTimerRecord(
                    row.getString("id"), row.getString("peer"), row.getInt("mode"),
                    row.getLong("wall"), row.getLong("elapsed"), row.getInt("boot"),
                    row.getLong("deliveryWall"), row.getLong("deliveryElapsed")
                )
            }.getOrNull()
        }.toList()
    }

    override fun save(records: Collection<SleepTimerRecord>) {
        val contents = records.joinToString("\n") {
            JSONObject().put("id", it.token).put("peer", it.address).put("mode", it.mode)
                .put("wall", it.endWall).put("elapsed", it.endElapsed).put("boot", it.boot)
                .put("deliveryWall", it.deliveryWall).put("deliveryElapsed", it.deliveryElapsed).toString()
        }
        data.writeBytes(contents.encodeToByteArray())
    }
}

internal class AndroidTimerAlarms(private val context: Context) : TimerAlarms {
    private val manager = context.getSystemService(AlarmManager::class.java)
    private fun request(token: String, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, 0, Intent(context, SleepTimerReceiver::class.java).apply { identifier = token },
        PendingIntent.FLAG_IMMUTABLE or flags
    )

    override fun arm(token: String, delayMillis: Long) {
        manager.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMillis,
            requireNotNull(request(token, PendingIntent.FLAG_UPDATE_CURRENT))
        )
    }

    override fun cancel(token: String) {
        val pending = request(token, PendingIntent.FLAG_NO_CREATE) ?: return
        manager.cancel(pending)
        pending.cancel()
    }
}

internal fun Context.createSleepTimers(): SleepTimers {
    val boot by lazy { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1) }
    return SleepTimers(TimerFile(File(noBackupFilesDir, "listening-timers")), AndroidTimerAlarms(this)) {
        TimerClock(System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot)
    }
}

internal suspend fun runTimerTask(action: suspend () -> Unit): Boolean = try {
    action()
    true
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Log.w("SleepTimer", "Could not update a listening timer", error)
    false
}

class SleepTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.identifier ?: return
        val app = context.applicationContext as LibrePodsApplication
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000) {
                    runTimerTask {
                        if (app.sleepTimers.fire(token) && app.activeService.value == null &&
                            app.appDataRepository.awaitInitialized()) app.startAccessoryService()
                    }
                }
            } finally {
                result?.finish()
            }
        }
    }
}
