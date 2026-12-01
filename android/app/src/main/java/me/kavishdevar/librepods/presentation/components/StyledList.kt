package me.kavishdevar.librepods.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.AndroidUiModes.UI_MODE_NIGHT_YES
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.Wallpapers.GREEN_DOMINATED_EXAMPLE
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.presentation.theme.AppleSettingsCardShape
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.theme.sectionHeader

@Composable
fun StyledList(
    modifier: Modifier = Modifier,
    title: String? = null,
    description: String? = null,
    content: @Composable StyledListScope.() -> Unit
) {
    val scope = StyledListScope()
    scope.content()

    val m3eEnabled = LocalDesignSystem.current == DesignSystem.Material
    Column(modifier) {
        SettingsCard(title, m3eEnabled, radius = 24.dp) {
            if (m3eEnabled && description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(0.8f),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            scope.items.forEachIndexed { index, item ->
                item(index, scope.items.size)
            }
            Spacer(modifier = Modifier.height(if(m3eEnabled) 4.dp else 0.dp))
        }
    }
    if (!m3eEnabled && description != null) {
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmallEmphasized,
            color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
    }
}

@Composable
internal fun SettingsCard(
    title: String?, material: Boolean, radius: Dp, modifier: Modifier = Modifier.fillMaxWidth(),
    headingPadding: Dp = 12.dp, highlight: Boolean = false, content: @Composable () -> Unit,
) {
    ListHeading(title, material, headingPadding)
    val shape = if (material) RoundedCornerShape(radius) else AppleSettingsCardShape
    val fill = when {
        !material -> MaterialTheme.colorScheme.surface
        highlight -> MaterialTheme.colorScheme.primaryContainer
        else -> Color.Transparent
    }
    Column(modifier.background(fill, shape).clip(shape)) { content() }
}

@Composable
internal fun ListDivider(index: Int, count: Int, material: Boolean, start: Dp = 0.dp, end: Dp = 0.dp) {
    if (index + 1 == count) return
    if (material) Spacer(Modifier.height(2.dp))
    else HorizontalDivider(Modifier.padding(start = start, end = end), thickness = 1.dp, color = Color(0x40888888))
}

@Composable
internal fun ListHeading(title: String?, material: Boolean, bottom: Dp = 12.dp) {
    if (title == null) return
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.background(if (material) Color.Transparent else colors.surfaceContainer)
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = if (material) bottom else 4.dp)
    ) {
        Text(
            title, style = MaterialTheme.typography.labelSmallEmphasized,
            color = if (material) colors.primary else colors.sectionHeader
        )
    }
}

@Composable
internal fun segmentedItemShapes(index: Int, count: Int) = ListItemDefaults.shapes().run {
    val outer = 24.dp
    val inner = 8.dp
    val top = if (count == 1 || index == 0) outer else inner
    val bottom = if (count == 1 || index == count - 1) outer else inner
    val round = RoundedCornerShape(outer)
    copy(
        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
        pressedShape = round, selectedShape = round, hoveredShape = round
    )
}

class StyledListScope {
    internal val items =
        mutableListOf<@Composable (Int, Int) -> Unit>()

    fun item(
        content: @Composable (index: Int, count: Int) -> Unit
    ) {
        items += content
    }
}

@Preview(showBackground = true, wallpaper = GREEN_DOMINATED_EXAMPLE, uiMode = UI_MODE_NIGHT_YES)
@Composable
fun StyledListDemo() {
    LibrePodsTheme(
        m3eEnabled = true
    ) {
        val backgroundC = MaterialTheme.colorScheme.background
        StyledScaffold(
            title = "${backgroundC.red}, ${backgroundC.green}, ${backgroundC.blue}"
        ) {
            Column (
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                Spacer(modifier = Modifier.height(56.dp))
                StyledList(
                    title = "hello"
                ) {
                    for (i in 0..2) {
                        StyledListItem(
                            name = i.toString(),
                            onClick = {}
                        )
                    }
                    val checked = remember { mutableStateOf(false) }
                    StyledToggle(
                        label = "Test",
                        description = "Lorem ipsum dolor sit amet, consectetur adipiscing elit mollit anim id est laborum.",
                        checked = checked.value,
                        onCheckedChange = { checked.value = it },
                    )
                }
            }
        }
    }
}
