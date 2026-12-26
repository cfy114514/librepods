package me.kavishdevar.librepods.utils

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object XposedState {
    var isAvailable by mutableStateOf(false)
    var bluetoothScopeEnabled by mutableStateOf(false)
}
