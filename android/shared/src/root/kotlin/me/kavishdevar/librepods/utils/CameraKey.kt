package me.kavishdevar.librepods.utils

/** Only the user-enabled FOSS remote and the compatibility build can send the camera key. */
internal fun sendCameraKey(allowed: () -> Boolean): Boolean =
    CameraRemoteCommand(launch = {
        ProcessBuilder("su", "-c", "echo LibrePodsCameraReady; read request && [ \"${'$'}request\" = shoot ] && input keyevent 27")
            .redirectErrorStream(true).start()
    }).capture(allowed)
