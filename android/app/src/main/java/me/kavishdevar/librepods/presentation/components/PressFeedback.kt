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

@file:Suppress("unused")

package me.kavishdevar.librepods.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

@Composable
internal fun Modifier.quietClick(onClick: () -> Unit): Modifier =
    clickable(onClick = onClick, indication = null, interactionSource = remember { MutableInteractionSource() })

internal fun Modifier.pressFeedback(
    enabled: Boolean = true, onPressed: (Boolean) -> Unit, onTap: (() -> Unit)? = null
): Modifier = pointerInput(Unit) {
    detectTapGestures(
        onPress = {
            if (enabled) {
                onPressed(true)
                tryAwaitRelease()
                onPressed(false)
            }
        },
        onTap = onTap?.let { click -> { if (enabled) click() } }
    )
}
