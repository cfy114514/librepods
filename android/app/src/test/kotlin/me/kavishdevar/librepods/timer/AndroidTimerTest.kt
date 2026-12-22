package me.kavishdevar.librepods.timer

import android.app.AlarmManager
import android.app.Application
import android.content.ComponentName
import me.kavishdevar.librepods.utils.SleepTimerRecord
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class AndroidTimerTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun alarmsHaveUniqueImmutableTokensAndTargetAnInternalReceiver() {
        val alarms = AndroidTimerAlarms(context)
        val manager = shadowOf(context.getSystemService(AlarmManager::class.java))
        alarms.arm("first", 1_000L)
        alarms.arm("second", 2_000L)
        alarms.arm("first", 3_000L)
        assertEquals(2, manager.scheduledAlarms.size)
        alarms.cancel("second")
        val operation = manager.scheduledAlarms.single().operation!!
        assertTrue(operation.isImmutable)
        val intent = shadowOf(operation).savedIntent
        assertEquals("first", intent.identifier)
        assertEquals(ComponentName(context, SleepTimerReceiver::class.java), intent.component)
        alarms.cancel("first")
        assertTrue(manager.scheduledAlarms.isEmpty())
    }

    @Test fun atomicFileRestoresBothTimersAndIgnoresAnInvalidRow() {
        val file = File(context.noBackupFilesDir, "test-timers")
        val storage = TimerFile(file)
        val first = SleepTimerRecord("one", "AA:BB:CC:DD:EE:01", 3, 1001, 876, 1)
        val second = SleepTimerRecord("two", "AA:BB:CC:DD:EE:02", 4, 900, 600, 2, 1500, 1200)
        storage.save(listOf(first, second))
        file.appendText("\npartial")
        assertEquals(listOf(first, second), TimerFile(file).load())
        storage.save(emptyList())
        assertTrue(TimerFile(file).load().isEmpty())
    }
}
