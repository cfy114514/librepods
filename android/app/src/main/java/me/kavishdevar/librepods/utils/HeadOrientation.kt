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

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.bluetooth.HeadTrackingMotion

data class Orientation(val pitch: Float = 0f, val yaw: Float = 0f)
data class Acceleration(val vertical: Float = 0f, val horizontal: Float = 0f)

object HeadTracking {
    private val _orientation = MutableStateFlow(Orientation())
    val orientation = _orientation.asStateFlow()

    private val _acceleration = MutableStateFlow(Acceleration())
    val acceleration = _acceleration.asStateFlow()

    private val sample = FloatArray(4)

    @Synchronized
    internal fun processMotion(motion: HeadTrackingMotion) {
        if (!NativeHeadOrientation.sample(motion.o2, motion.o3, motion.vertical, motion.horizontal, sample)) return
        val orientation = Orientation(sample[0], sample[1])
        val acceleration = Acceleration(sample[2], sample[3])
        _orientation.value = orientation
        _acceleration.value = acceleration
    }

    @Synchronized
    fun reset() {
        NativeHeadOrientation.reset()
        _orientation.value = Orientation()
        _acceleration.value = Acceleration()
    }
}

private object NativeHeadOrientation {
    init { System.loadLibrary("librepods_core") }
    external fun sample(o2: Int, o3: Int, vertical: Int, horizontal: Int, output: FloatArray): Boolean
    external fun reset()
}
