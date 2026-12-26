package me.kavishdevar.librepods.presentation.screens.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.R as CoreR

@Composable
internal fun WelcomePage(onReadPolicy: () -> Unit) {
    BoxWithConstraints(
        Modifier.widthIn(max = 880.dp).fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val landscape = maxWidth >= 560.dp && maxWidth > maxHeight
        val fontScale = LocalDensity.current.fontScale
        val compact = maxHeight < 590.dp || fontScale > 1.35f
        if (landscape && maxHeight < 220.dp + 110.dp * fontScale) {
            // On short windows let both columns scroll together, so the logo
            // never takes all the space available to the action.
            val artSize = minOf(154.dp, maxHeight * 0.4f)
            Row(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Column(Modifier.weight(0.46f), horizontalAlignment = Alignment.CenterHorizontally) {
                    WelcomeArtwork(artSize)
                    Spacer(Modifier.height(12.dp))
                    WelcomeHeading()
                }
                Column(Modifier.weight(0.54f), horizontalAlignment = Alignment.CenterHorizontally) {
                    WelcomeAction(compact = true, onReadPolicy)
                }
            }
        } else if (landscape) {
            val artSize = minOf(320.dp, maxHeight * 0.82f, maxWidth * 0.37f)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                WelcomeArtwork(artSize)
                WelcomeMessage(compact, null, onReadPolicy)
            }
        } else {
            val artSize = if (maxHeight < 430.dp) null else minOf(240.dp, maxHeight * 0.32f, maxWidth * 0.56f)
            WelcomeMessage(compact, artSize, onReadPolicy)
        }
    }
}

@Composable
private fun WelcomeArtwork(size: Dp) {
    val tint = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier.size(size).drawBehind {
            val radius = this.size.minDimension / 2
            drawCircle(tint.copy(alpha = 0.06f), radius)
            drawCircle(tint.copy(alpha = 0.14f), radius * 0.87f, style = Stroke(1.dp.toPx()))
            drawCircle(tint.copy(alpha = 0.10f), radius * 0.73f)
        },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(CoreR.drawable.img_airpods_pro_3_buds),
            contentDescription = null,
            modifier = Modifier.fillMaxWidth(0.72f)
        )
    }
}

@Composable
private fun WelcomeMessage(compact: Boolean, artwork: Dp?, onReadPolicy: () -> Unit) {
    Column(
        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (artwork != null) {
            WelcomeArtwork(artwork)
            Spacer(Modifier.height(if (compact) 16.dp else 28.dp))
        }
        WelcomeHeading()
        Spacer(Modifier.height(12.dp))
        WelcomeAction(compact, onReadPolicy)
    }
}

@Composable
private fun WelcomeHeading() {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Text(
        text = stringResource(R.string.welcome_to_appname),
        modifier = Modifier.fillMaxWidth(),
        style = type.headlineMedium.copy(lineHeight = 1.15.em),
        autoSize = TextAutoSize.StepBased(16.sp, 28.sp, 1.sp),
        maxLines = 1,
        color = colors.primary,
        textAlign = TextAlign.Center
    )
    Text(
        text = stringResource(R.string.app_name),
        modifier = Modifier.fillMaxWidth().semantics { heading() },
        style = type.displayLargeEmphasized.copy(lineHeight = 1.12.em),
        autoSize = TextAutoSize.StepBased(14.sp, 60.sp, 1.sp),
        maxLines = 1,
        color = lerp(colors.tertiary, colors.onSurface, 0.15f),
        textAlign = TextAlign.Center
    )
}

@Composable
private fun WelcomeAction(compact: Boolean, onReadPolicy: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val policy = stringResource(R.string.onboarding_read_privacy)
    Text(
        text = stringResource(R.string.app_description),
        modifier = Modifier.widthIn(max = 332.dp),
        style = type.bodyLarge,
        color = colors.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(if (compact) 22.dp else 40.dp))
    Button(
        onClick = onReadPolicy,
        modifier = Modifier.heightIn(min = 56.dp).semantics { contentDescription = policy },
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
    ) {
        Text(
            policy,
            modifier = Modifier.weight(1f, fill = false).width(IntrinsicSize.Max),
            textAlign = TextAlign.Center,
            style = type.titleMedium
        )
        Spacer(Modifier.width(12.dp))
        Icon(Icons.AutoMirrored.Default.ArrowForward, contentDescription = null)
    }
}
