package me.kavishdevar.librepods.presentation.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import kotlin.math.min

@Composable
internal fun DeviceConnectionIcon(
    name: String,
    icon: String,
    state: ConnectionState,
    connectable: Boolean,
    onToggle: () -> Unit,
    compact: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val background = animateColorAsState(
        when {
            state == ConnectionState.CONNECTED -> colors.primaryContainer
            connectable -> colors.secondaryContainer
            else -> colors.surfaceDim
        }, label = "Accessory background"
    )
    val tint by animateColorAsState(
        when {
            state == ConnectionState.CONNECTED -> colors.onPrimaryContainer
            connectable -> colors.onSecondaryContainer
            else -> colors.onSurface
        }, label = "Accessory tint"
    )
    val action = when {
        state == ConnectionState.CONNECTED -> stringResource(R.string.disconnect)
        connectable -> stringResource(R.string.connect)
        else -> null
    }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val toggle = if (action == null) Modifier else Modifier.clickable(
        interactionSource = interaction,
        indication = null,
        onClickLabel = action,
        role = Role.Button,
        onClick = onToggle
    )

    val shape = if (LocalDesign.current.system == DesignSystem.Apple) {
        // The Apple design uses a fixed rounded square. It needs no rotating morphs.
        val radius by animateFloatAsState(if (pressed) 24f else 16f, label = "Accessory corner")
        Modifier.drawWithCache {
            val outline = RoundedCornerShape(radius.dp).createOutline(size, layoutDirection, this)
            onDrawBehind { drawOutline(outline, background.value) }
        }
    } else {
        Modifier.materialConnectionShape(state, pressed) { background.value }
    }

    Box(Modifier.size(if (compact) 52.dp else 72.dp).then(toggle).then(shape), contentAlignment = Alignment.Center) {
        Icon(
            imageVector = LocalIcons.current.fromName(icon) ?: LocalIcons.current.Headphones,
            contentDescription = if (action == null) null else name,
            modifier = Modifier.size(if (compact) 28.dp else 32.dp),
            tint = tint
        )
    }
}

@Composable
private fun Modifier.materialConnectionShape(
    state: ConnectionState,
    pressed: Boolean,
    color: () -> Color
): Modifier {
    // Build the full morph sequence only for a visible, connecting accessory.
    val connecting = state == ConnectionState.CONNECTING
    val shapes = remember(connecting, state) {
        if (connecting) {
            val sequence = listOf(
                MaterialShapes.Cookie4Sided, MaterialShapes.SoftBurst, MaterialShapes.Cookie9Sided,
                MaterialShapes.Pentagon, MaterialShapes.Pill, MaterialShapes.Sunny,
                MaterialShapes.Cookie4Sided, MaterialShapes.Oval, MaterialShapes.Cookie4Sided
            ).map { it.normalized() }
            sequence.zipWithNext { a, b -> Morph(a, b) }
        } else {
            val icon = when (state) {
                ConnectionState.CONNECTED -> MaterialShapes.SoftBurst
                ConnectionState.AVAILABLE -> MaterialShapes.Cookie12Sided
                ConnectionState.DISCONNECTING -> MaterialShapes.Cookie4Sided
                else -> MaterialShapes.Circle
            }
            listOf(Morph(icon.normalized(), MaterialShapes.Cookie4Sided.normalized()))
        }
    }
    val progress = if (connecting) {
        rememberInfiniteTransition(label = "Connecting").animateFloat(
            initialValue = 0f, targetValue = shapes.size.toFloat(),
            animationSpec = infiniteRepeatable(tween(shapes.size * 650, easing = LinearEasing)),
            label = "Connecting shape"
        )
    } else {
        animateFloatAsState(if (pressed) 1f else 0f, label = "Accessory press")
    }

    return drawWithCache {
        val step = progress.value.coerceIn(0f, shapes.size.toFloat())
        val index = step.toInt().coerceAtMost(shapes.lastIndex)
        val path = shapes[index].toPath(progress = step - index)
        val bounds = path.getBounds()
        val scale = min(size.width / bounds.width, size.height / bounds.height) * 0.9f
        path.transform(Matrix().apply { scale(scale, scale) })
        path.translate(size.center - path.getBounds().center)
        onDrawBehind {
            rotate(if (connecting) step * 90f else 0f) { drawPath(path, color()) }
        }
    }
}
