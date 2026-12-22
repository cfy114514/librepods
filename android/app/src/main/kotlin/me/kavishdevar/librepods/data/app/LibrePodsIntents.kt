package me.kavishdevar.librepods.data.app

object LibrePodsIntents {
    const val ACTION_STOP_RECORDING = "me.kavishdevar.librepods.action.STOP_RECORDING"
    const val ACTION_CONNECT = "me.kavishdevar.librepods.action.CONNECT"
    const val ACTION_SET_ANC_MODE = "me.kavishdevar.librepods.action.SET_ANC_MODE"

    object Extras {
        const val MAC_ADDRESS = "me.kavishdevar.librepods.extra.MAC_ADDRESS"
        const val RECORDING = "me.kavishdevar.librepods.extra.RECORDING"
        const val SESSION = "me.kavishdevar.librepods.extra.SESSION"
        const val ANC_MODE = "me.kavishdevar.librepods.extra.ANC_MODE"
    }
}
