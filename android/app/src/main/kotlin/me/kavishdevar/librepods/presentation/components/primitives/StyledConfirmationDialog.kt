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

package me.kavishdevar.librepods.presentation.components.primitives

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LocalDesign

@Composable
fun StyledConfirmationDialog(
    visible: Boolean,
    title: String,
    message: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    details: (@Composable () -> Unit)? = null
) {
    if (!visible) return
    StyledDialogFrame(title, onDismiss) {
        val apple = LocalDesign.current.system == DesignSystem.Apple
        val colors = MaterialTheme.colorScheme
        val type = MaterialTheme.typography
        val align = if (apple) TextAlign.Center else TextAlign.Start
        Text(message, Modifier.fillMaxWidth(), style = type.bodyMedium, textAlign = align)
        details?.invoke()
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.3f) 1 else 2
        ) {
            if (apple) {
                StyledButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(dismissText, style = type.bodyMedium, textAlign = TextAlign.Center)
                }
                StyledButton(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    surfaceColor = colors.primary
                ) {
                    Text(confirmText, style = type.bodyMedium, textAlign = TextAlign.Center, color = colors.onPrimary)
                }
            } else {
                TextButton(onClick = materialClick(onDismiss), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(dismissText, color = colors.onSurface, style = type.labelLarge, textAlign = TextAlign.Center)
                }
                TextButton(onClick = materialClick(onConfirm), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(confirmText, style = type.labelLarge, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
internal fun StyledDialogFrame(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val apple = LocalDesign.current.system == DesignSystem.Apple
    // A separate window owns back and accessibility focus in both designs. Keep the
    // text and actions in one scrollable viewport, even at maximum system font size.
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false)
    ) {
        val colors = MaterialTheme.colorScheme
        val type = MaterialTheme.typography
        val align = if (apple) TextAlign.Center else TextAlign.Start
        Surface(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                .widthIn(max = if (apple) 360.dp else 420.dp)
                .fillMaxWidth()
                .semantics { paneTitle = title },
            shape = RoundedCornerShape(if (apple) 40.dp else 28.dp),
            color = if (apple) colors.surfaceContainer else colors.surfaceContainerHigh,
            contentColor = colors.onSurface
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    title,
                    modifier = Modifier.fillMaxWidth().semantics { heading() },
                    style = if (apple) type.titleMedium else type.titleMediumEmphasized,
                    textAlign = align
                )
                content()
            }
        }
    }
}
