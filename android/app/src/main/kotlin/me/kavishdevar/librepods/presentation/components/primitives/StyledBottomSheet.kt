package me.kavishdevar.librepods.presentation.components.primitives

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import me.kavishdevar.librepods.presentation.design.glassHighlight
import me.kavishdevar.librepods.presentation.design.glassLens

@Composable
internal fun sheetUsesGlass() = LocalGlassEffects.current &&
    !LocalAccessibilitySettings.current.increaseContrast && LocalDensity.current.fontScale <= 1.3f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StyledBottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    backdrop: LayerBackdrop,
    content: @Composable () -> Unit
) {
    if (!visible) return
    val glass = sheetUsesGlass()
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val shape = RoundedCornerShape(32.dp)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (glass) Color.Transparent else surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = null,
        shape = shape,
        modifier = Modifier.padding(4.dp)
    ) {
        val effect = if (!glass) Modifier else Modifier.drawBackdrop(
            backdrop = backdrop,
            highlight = { glassHighlight(true) },
            shape = { shape },
            effects = {
                vibrancy()
                blur(4.dp.toPx())
                glassLens(12.dp.toPx(), 48.dp.toPx(), true)
            },
            onDrawSurface = { drawRect(surface.copy(alpha = 0.83f)) }
        )
        Box(
            modifier = Modifier.fillMaxWidth().clip(shape).then(effect)
                .padding(top = 16.dp, start = 16.dp, end = 16.dp)
        ) {
            // Modal content has its own Android view and density. Descendants
            // must respect the same fallback as the sheet surface.
            CompositionLocalProvider(LocalGlassEffects provides glass) { content() }
        }
    }
}
