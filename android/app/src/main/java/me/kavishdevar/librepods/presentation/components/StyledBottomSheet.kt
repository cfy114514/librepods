package me.kavishdevar.librepods.presentation.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StyledBottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    backdrop: LayerBackdrop,
    opaque: Boolean = false,
    dismissEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    if (!visible) return

    val isDarkTheme = isSystemInDarkTheme()
    val allowDismiss by rememberUpdatedState(dismissEnabled)
    val confirmTransition: (SheetValue) -> Boolean = remember {
        { target -> target != SheetValue.Hidden || allowDismiss }
    }
    val sheetState = rememberModalBottomSheetState(confirmValueChange = confirmTransition)

    val isExpanded =  sheetState.targetValue == SheetValue.Expanded

    val progress by animateFloatAsState(
        targetValue = if (isExpanded) 1f else 0f,
        label = "sheetProgress"
    )

    val animatedCorner = lerp(48.dp, 42.dp, progress)
    val surfaceColor = MaterialTheme.colorScheme.surface
    val useOpaqueMaterialSurface = opaque && surfaceColor.alpha == 1f &&
        LocalDesignSystem.current == DesignSystem.Material
    val scrimColor = if (opaque) {
        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.18f)
    } else {
        Color.Transparent
    }

    val shape = RoundedCornerShape(animatedCorner)
    val fill = when {
        opaque -> surfaceColor
        isDarkTheme -> Color.DarkGray.copy(alpha = 0.3f)
        else -> Color(0xFFE0E0E0).copy(alpha = 0.45f)
    }
    ModalBottomSheet(
        onDismissRequest = { if (allowDismiss) onDismiss() }, sheetState = sheetState,
        containerColor = if (opaque) surfaceColor else Color.Transparent,
        dragHandle = {}, shape = shape, scrimColor = scrimColor, modifier = Modifier.padding(4.dp)
    ) {
        val surface = if (useOpaqueMaterialSurface) {
            Modifier.opaqueModalSurface(shape, fill)
        } else {
            Modifier.modalGlass(backdrop, exportedBackdrop = null, shape = shape, fill = fill)
        }
        Box(
            Modifier.fillMaxWidth().then(surface).padding(top = 24.dp).padding(horizontal = 16.dp)
        ) {
            content()
        }
    }
}

private fun Modifier.opaqueModalSurface(shape: Shape, fill: Color): Modifier =
    // Keep the default highlight and shadow without sampling or filtering the background.
    clip(shape).drawBackdrop(
        backdrop = emptyBackdrop(), shape = { shape }, effects = {},
        onDrawSurface = { drawRect(fill) }
    )

internal fun Modifier.modalGlass(backdrop: LayerBackdrop, exportedBackdrop: LayerBackdrop?, shape: Shape, fill: Color): Modifier =
    clip(shape).drawBackdrop(
        backdrop = backdrop, exportedBackdrop = exportedBackdrop, shape = { shape },
        effects = {
            vibrancy()
            blur(4.dp.toPx())
            lens(12.dp.toPx(), 48.dp.toPx(), true)
        },
        onDrawSurface = { drawRect(fill) }
    )
