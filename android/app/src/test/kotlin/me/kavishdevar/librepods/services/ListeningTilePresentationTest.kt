package me.kavishdevar.librepods.services

import android.app.Application
import android.service.quicksettings.Tile
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.ListeningTarget
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
class ListeningTilePresentationTest {
    @Test fun sameSystemTileClearsStaleStatusIconAndDeviceOnEveryTransition() {
        val context = RuntimeEnvironment.getApplication()
        val tile = Shadow.newInstanceOf(Tile::class.java)
        val pair = TileAction.Reconnect(MacAddress("02:01:02:03:04:05"), 5, "Max • 50%")
        val active = ListeningTarget(pair.address, 8, "Pro L + R", true, listOf(1, 2), 2)
        fun verify(
            action: TileAction, label: Int, name: String, spoken: Int = label,
            icon: Int = R.drawable.ic_airpods, state: Int = Tile.STATE_INACTIVE,
        ) {
            tile.showListeningAction(context, action)
            assertEquals(context.getString(label), tile.label)
            assertEquals(name, tile.subtitle)
            assertEquals(context.getString(R.string.listening_tile_description, name, context.getString(spoken)),
                tile.contentDescription)
            assertEquals(icon, tile.icon.resId)
            assertEquals(state, tile.state)
        }
        verify(pair, R.string.tap_to_reconnect, pair.name)
        verify(pair.copy(audio = Reconnect.Pending), R.string.connecting, pair.name)
        verify(pair.copy(audio = Reconnect.Failed), R.string.storage_retry, pair.name, R.string.bluetooth_reconnect_failed)
        verify(pair.copy(audio = Reconnect.Ready), R.string.tap_to_reconnect, pair.name)
        verify(TileAction.Cycle(active), R.string.noise_cancellation, active.name,
            icon = R.drawable.ic_noise_cancellation, state = Tile.STATE_ACTIVE)
        verify(TileAction.Cycle(active.copy(current = 1)), R.string.off, active.name,
            icon = R.drawable.ic_listening_off)
        verify(TileAction.Choose, R.string.listening_mode, context.getString(R.string.select_listening_device))
        verify(TileAction.OpenApp, R.string.listening_mode, context.getString(R.string.app_name))
    }
}
