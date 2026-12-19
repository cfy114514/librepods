package me.kavishdevar.librepods.presentation.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem

internal val LocalSheetPageBackdrop = compositionLocalOf<SheetPageBackdrop?> { null }

internal class SheetPageBackdrop(
    val layer: LayerBackdrop,
    val mountedSheets: MutableIntState,
    private val recording: Boolean,
) {
    private val recorded = mutableStateOf(false)
    val ready get() = !recording || recorded.value

    val modifier = if (recording) {
        Modifier.drawWithContent {
            drawContent()
            // The inner layerBackdrop has finished recording when drawContent returns.
            if (!recorded.value && size.width > 0f && size.height > 0f) recorded.value = true
        }.layerBackdrop(layer)
    } else {
        Modifier
    }
}

@Composable
internal fun rememberSheetPageBackdrop(requested: Boolean, source: Any): SheetPageBackdrop {
    val layer = rememberLayerBackdrop()
    val mountedSheets = remember { mutableIntStateOf(0) }
    val recording = LocalDesignSystem.current == DesignSystem.Apple &&
        (requested || mountedSheets.intValue > 0)
    return remember(layer, recording, source) { SheetPageBackdrop(layer, mountedSheets, recording) }
}

@Composable
internal fun SettingsBottomSheet(
    onDismiss: () -> Unit, backdrop: LayerBackdrop, @StringRes closeLabel: Int,
    modifier: Modifier = Modifier, verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    dismissEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit,
) = StyledBottomSheet(visible = true, onDismiss = onDismiss, backdrop = backdrop,
    opaque = LocalDesignSystem.current == DesignSystem.Material, dismissEnabled = dismissEnabled) {
    Column(modifier, verticalArrangement = verticalArrangement) {
        content()
        TextButton(onDismiss, Modifier.align(Alignment.End), enabled = dismissEnabled) {
            Text(stringResource(closeLabel))
        }
    }
}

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

    val page = LocalSheetPageBackdrop.current?.takeIf { it.layer === backdrop }
    if (page != null) {
        var mounted by remember { mutableStateOf(false) }
        // A replacement page source needs a fresh recording for new sheets.
        if (!page.ready && !mounted) return
        // Keep recording until the dialog has been removed by ModalBottomSheet's disposal.
        DisposableEffect(page.mountedSheets) {
            mounted = true
            page.mountedSheets.intValue++
            onDispose { page.mountedSheets.intValue-- }
        }
    }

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
