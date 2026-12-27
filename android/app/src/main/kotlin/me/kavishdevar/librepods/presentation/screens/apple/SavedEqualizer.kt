package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.icons.LocalIcons

private data class CurveChange(val next: CustomEq?)

@Composable
private fun levels(curve: CustomEq): String {
    val locale = LocalLocale.current.platformLocale
    val low = stringResource(R.string.eq_low)
    val mid = stringResource(R.string.eq_mid)
    val high = stringResource(R.string.eq_high)
    return "%s %d · %s %d · %s %d".format(locale, low, curve.low, mid, curve.mid, high, curve.high)
}

@Composable
internal fun SavedEqualizer(
    edit: EqualizerEdit,
    saved: CustomEq?,
    enabled: Boolean,
    save: (previous: CustomEq?, next: CustomEq?) -> Unit
) {
    val different by remember(edit, saved) { derivedStateOf { saved != edit.value } }
    var confirmation by remember(edit, saved) { mutableStateOf<CurveChange?>(null) }
    val compare = saved != null && different
    StyledList(
        description = stringResource(if (compare) R.string.eq_compare_hint else R.string.eq_saved_hint)
    ) {
        if (saved != null) {
            styledListItem(
                contentText = stringResource(R.string.eq_use_curve),
                supportingText = levels(saved),
                orientation = StyledListItemOrientation.Vertical,
                enabled = enabled && different,
                selected = !different,
                onClick = { if (enabled) edit.restore(saved) }
            )
        }
        styledListItem(
            contentText = stringResource(if (saved == null) R.string.eq_save_curve else R.string.eq_replace_curve),
            leadingContent = if (saved == null) {
                { Icon(LocalIcons.current.Save, null, Modifier.size(22.dp)) }
            } else null,
            enabled = enabled && different,
            onClick = {
                val curve = edit.value
                if (enabled && curve.isEnabled() && curve != saved) {
                    if (saved == null) save(null, curve)
                    else confirmation = CurveChange(curve)
                }
            }
        )
        if (saved != null) {
            styledListItem(
                contentText = stringResource(R.string.eq_remove_curve),
                onClick = { confirmation = CurveChange(null) }
            )
        }
    }

    val change = confirmation ?: return
    if (saved == null) return
    val action = if (change.next == null) R.string.eq_remove_curve else R.string.eq_replace_curve
    StyledConfirmationDialog(
        visible = true,
        title = stringResource(action),
        message = stringResource(R.string.eq_local_copy),
        confirmText = stringResource(android.R.string.ok),
        dismissText = stringResource(R.string.cancel),
        onDismiss = { confirmation = null },
        onConfirm = {
            confirmation = null
            save(saved, change.next)
        }
    ) {
        val next = change.next
        if (next == null) {
            Text(levels(saved), style = MaterialTheme.typography.bodyMedium)
        } else {
            val locale = LocalLocale.current.platformLocale
            val labels = listOf(R.string.eq_low, R.string.eq_mid, R.string.eq_high)
            for (band in EqBand.entries) {
                val before = band.read(saved)
                val after = band.read(next)
                if (before == after) continue
                Text(
                    "%s %d → %d".format(locale, stringResource(labels[band.ordinal]), before, after),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}
