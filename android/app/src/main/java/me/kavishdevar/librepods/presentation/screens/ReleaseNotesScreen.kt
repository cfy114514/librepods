package me.kavishdevar.librepods.presentation.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.CarouselDefaults
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.AndroidUiModes.UI_MODE_NIGHT_NO
import androidx.compose.ui.tooling.preview.AndroidUiModes.UI_MODE_NIGHT_YES
import androidx.compose.ui.tooling.preview.Devices.PIXEL_9_PRO_XL
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.Wallpapers.GREEN_DOMINATED_EXAMPLE
import androidx.compose.ui.tooling.preview.Wallpapers.RED_DOMINATED_EXAMPLE
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.updates.UpdateItem
import me.kavishdevar.librepods.data.updates.updates
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReleaseNotesScreen(
    updates: List<UpdateItem>,
    releaseNotesShown: () -> Unit
) {
    val state = rememberCarouselState { updates.size + 1 }
    val demoDesign = LocalDesignSystem.current

    LibrePodsTheme(m3eEnabled = true) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding()))
            Text(
                text = stringResource(R.string.what_s_new),
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )

            val versionName = BuildConfig.VERSION_NAME.removeSuffix("-debug").removeSuffix("-play")
            val url = "https://github.com/kavishdevar/librepods/releases/v$versionName"
            val link = LinkAnnotation.Url(url, TextLinkStyles(style = SpanStyle(color = MaterialTheme.colorScheme.primary)))
            val versionLabel = "${stringResource(R.string.version)} $versionName"
            Text(
                text = buildAnnotatedString { withLink(link) { append(versionLabel) } },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.tertiary,
                textDecoration = TextDecoration.Underline
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalUncontainedCarousel(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                state = state,
                itemSpacing = 16.dp,
                contentPadding = PaddingValues(horizontal = 16.dp),
                itemWidth = LocalWindowInfo.current.containerDpSize.width - 64.dp,
                flingBehavior = CarouselDefaults.singleAdvanceFlingBehavior(state)
            ) { index ->

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = rememberMaskShape(RoundedCornerShape(48.dp)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (index == updates.size) ReleaseNotesContinue(releaseNotesShown)
                    else ReleaseNoteCard(updates[index], demoDesign)
                }
            }
            Spacer(modifier = Modifier.height(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()))
        }
    }
}

@Composable
private fun ReleaseNoteCard(item: UpdateItem, demoDesign: DesignSystem) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val outline = if (LocalInspectionMode.current) ::previewCardOutline else ::createTopWavyRectPath
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp)
                .heightIn(max = 700.dp).align(Alignment.TopCenter)
                .drawWithCache {
                    val path = outline(size.width, size.height, 52.dp.toPx(), 4.dp.toPx(), 36.dp.toPx())
                    onDrawWithContent {
                        drawContent()
                        drawPath(path, color = colors.tertiary, style = Stroke(4.dp.toPx()))
                    }
                }
        ) {
            Box(Modifier.padding(2.dp).clip(RoundedCornerShape(50.dp))) {
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density * 0.8f, density.fontScale),
                    LocalDesignSystem provides demoDesign
                ) { item.demoComposeable() }
            }
        }
        Box(
            Modifier.padding(12.dp).aspectRatio(1f)
                .background(colors.tertiary.copy(alpha = 0.9f), MaterialShapes.Arch.toShape())
                .align(Alignment.BottomCenter),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(stringResource(item.titleRes), color = colors.onTertiary, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.displayMediumEmphasized)
                Text(stringResource(item.descriptionRes), color = colors.onTertiary, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun ReleaseNotesContinue(onContinue: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val morph = remember { Morph(MaterialShapes.Cookie7Sided.normalized(), MaterialShapes.SoftBurst.normalized()) }
    val morphProgress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "morph"
    )
    val rotationSpeed by animateFloatAsState(if (pressed) 0f else 1f, tween(1200), label = "rotationSpeed")
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var previous = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            val elapsedSeconds = (frame - previous) / 1_000_000_000f
            previous = frame
            rotation += 60f * rotationSpeed * elapsedSeconds
        }
    }

    fun Modifier.handlePress(onTap: ((Offset) -> Unit)? = null) = pointerInput(Unit) {
        detectTapGestures(onTap = onTap, onPress = {
            pressed = true
            tryAwaitRelease()
            pressed = false
        })
    }

    val path = remember { CenteredMorphPath() }
    val color = MaterialTheme.colorScheme.tertiary
    Box(Modifier.fillMaxSize().handlePress(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(260.dp).handlePress { onContinue() }.drawBehind {
                val outline = path.get(morph, morphProgress, size, 0.9f)
                rotate(rotation) { drawPath(outline, color) }
            },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Default.ArrowForward, contentDescription = null,
                modifier = Modifier.size(100.dp), tint = MaterialTheme.colorScheme.onTertiary)
        }
    }
}

@Preview(uiMode = UI_MODE_NIGHT_YES, wallpaper = GREEN_DOMINATED_EXAMPLE, device = PIXEL_9_PRO_XL)
@Preview(uiMode = UI_MODE_NIGHT_NO, wallpaper = RED_DOMINATED_EXAMPLE, device = PIXEL_9_PRO_XL)
@Composable
fun ReleaseNotesScreenPreview() {
    LibrePodsTheme(m3eEnabled = false) { ReleaseNotesScreen(updates, releaseNotesShown = {}) }
}

fun createTopWavyRectPath(
    width: Float,
    height: Float,
    cornerRadius: Float,
    amplitude: Float,
    wavelength: Float
): Path = Path().also { path ->
    NativeCardShape.trace(path.asAndroidPath(), width, height, cornerRadius, amplitude, wavelength)
}

private object NativeCardShape {
    init { System.loadLibrary("librepods_core") }

    external fun trace(
        path: android.graphics.Path, width: Float, height: Float,
        radius: Float, amplitude: Float, wavelength: Float
    )
}

// Layoutlib renders previews on the host, where the Android JNI library is unavailable.
private fun previewCardOutline(
    width: Float,
    height: Float,
    cornerRadius: Float,
    amplitude: Float,
    wavelength: Float
): Path = Path().apply {
    moveTo(cornerRadius, 0f)
    var x = cornerRadius
    val end = width - cornerRadius - wavelength
    while (end.isFinite() && x < end && x + wavelength > x) {
        quadraticTo(x + wavelength / 4f, -amplitude, x + wavelength / 2f, 0f)
        quadraticTo(x + wavelength * 3f / 4f, amplitude, x + wavelength, 0f)
        x += wavelength
    }

    val diameter = 2 * cornerRadius
    val right = width - diameter
    val bottom = height - diameter
    arcTo(Rect(right, 0f, width, diameter), -90f, 90f, false)
    lineTo(width, height - cornerRadius)
    arcTo(Rect(right, bottom, width, height), 0f, 90f, false)
    lineTo(cornerRadius, height)
    arcTo(Rect(0f, bottom, diameter, height), 90f, 90f, false)
    lineTo(0f, cornerRadius)
    arcTo(Rect(0f, 0f, diameter, diameter), 180f, 90f, false)
    close()
}
