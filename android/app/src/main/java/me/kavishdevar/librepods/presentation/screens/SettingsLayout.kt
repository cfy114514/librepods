package me.kavishdevar.librepods.presentation.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.components.StyledButton
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem

@Composable
internal fun settingsTopPadding(material: Dp = 0.dp): Dp =
    if (LocalDesignSystem.current == DesignSystem.Material) material
    else WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 84.dp

@Composable
internal fun settingsBottomPadding(): Dp =
    if (LocalDesignSystem.current == DesignSystem.Material) 0.dp
    else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp

@Composable
internal fun PremiumPrompt(visible: Boolean, onClick: () -> Unit, before: Dp = 0.dp, after: Dp = 16.dp) {
    if (!visible) return
    if (before != 0.dp) Spacer(Modifier.height(before))
    StyledButton(
        onClick = onClick,
        backdrop = rememberLayerBackdrop(),
        modifier = Modifier.fillMaxWidth(),
        maxScale = 0.05f,
        surfaceColor = MaterialTheme.colorScheme.primary
    ) {
        Text(
            stringResource(R.string.unlock_advanced_features),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimary
        )
    }
    Spacer(Modifier.height(after))
}

@Composable
internal fun SettingsHost(content: @Composable (top: Dp, bottom: Dp) -> Unit) {
    Box(Modifier.settingsSurface()) {
        content(settingsTopPadding(), settingsBottomPadding())
    }
}

@Composable
internal fun SettingsPreview(material: Boolean, wrap: Boolean = material, content: @Composable () -> Unit) {
    LibrePodsTheme(m3eEnabled = material) {
        val size = if (wrap) Modifier.wrapContentHeight() else Modifier
        Box(size.background(MaterialTheme.colorScheme.surfaceContainer)) { content() }
    }
}

@Composable
internal fun MaterialCarouselPage(content: @Composable ColumnScope.() -> Unit) {
    LibrePodsTheme(m3eEnabled = true) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding()))
            content()
            Spacer(Modifier.height(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()))
        }
    }
}

@Composable
internal fun CenteredText(text: String, style: TextStyle, color: Color = MaterialTheme.colorScheme.primary) {
    Text(text, style = style, color = color, textAlign = TextAlign.Center)
}

@Composable
internal fun Modifier.settingsSurface(): Modifier =
    fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)

@Composable
internal fun Modifier.controlChoicesSurface(): Modifier =
    settingsSurface().verticalScroll(rememberScrollState()).padding(top = 8.dp)

@Composable
internal fun SettingsColumn(
    modifier: Modifier,
    spacing: Dp = 0.dp,
    alignment: Alignment.Horizontal = Alignment.Start,
    topPadding: Dp = settingsTopPadding(),
    bottomPadding: Dp = settingsBottomPadding(),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.padding(horizontal = 16.dp),
        verticalArrangement = if (spacing == 0.dp) Arrangement.Top else Arrangement.spacedBy(spacing),
        horizontalAlignment = alignment
    ) {
        Spacer(Modifier.height(topPadding))
        content()
        Spacer(Modifier.height(bottomPadding))
    }
}

/** Pages below the app bar have an additional 16 dp of space above and below their controls. */
@Composable
internal fun ScrollableSettingsPage(content: @Composable ColumnScope.() -> Unit) =
    ScrollableSettingsPage(0.dp, content = content)

@Composable
internal fun ScrollableSettingsPage(
    spacing: Dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit
) {
    SettingsColumn(
        modifier = modifier.settingsSurface().verticalScroll(rememberScrollState()),
        spacing = spacing,
        topPadding = settingsTopPadding() + 16.dp,
        bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp,
        content = content
    )
}

@Composable
internal fun <T> ChoiceList(
    choices: List<T>,
    label: @Composable (T) -> String,
    selected: (T) -> Boolean,
    enabled: (T) -> Boolean = { true },
    title: String? = null,
    description: String? = null,
    onSelect: ((T) -> Unit)?
) {
    StyledList(title = title, description = description) {
        for (choice in choices) {
            StyledListItem(
                name = label(choice), selected = selected(choice), enabled = onSelect != null && enabled(choice),
                onClick = onSelect?.let { select -> { select(choice) } }
            )
        }
    }
}
