package me.kavishdevar.librepods.presentation.screens.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.kyant.backdrop.backdrops.LayerBackdrop
import dev.chrisbanes.haze.HazeInput
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledBottomSheet
import me.kavishdevar.librepods.presentation.components.primitives.StyledIconButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledInputField
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.icons.LocalIcons

private const val CONTACT_ADDRESS = "contact@kavish.xyz"

internal fun IssueDetails.emailPreview() = "$device\n$android\nLibrePods $version · $source"

internal fun contactDraft(subject: String, body: String, details: IssueDetails? = null) =
    Intent(Intent.ACTION_SENDTO).apply {
        data = "mailto:".toUri()
        putExtra(Intent.EXTRA_EMAIL, arrayOf(CONTACT_ADDRESS))
        putExtra(Intent.EXTRA_SUBJECT, "LibrePods: $subject")
        putExtra(Intent.EXTRA_TEXT, if (details == null) body else "$body\n\n----------\n${details.emailPreview()}")
    }

@Composable
internal fun ContactDraftSheet(
    visible: Boolean,
    backdrop: LayerBackdrop,
    onDismiss: () -> Unit,
    open: (Intent) -> Boolean
) {
    // Keep the draft with this Settings entry, including across activity recreation.
    // Closing the sheet or failing to launch the email app leaves it editable.
    val subject = rememberTextFieldState()
    val description = rememberTextFieldState()
    var includeDetails by rememberSaveable { mutableStateOf(false) }
    StyledBottomSheet(visible, onDismiss, backdrop) {
        val ready by remember { derivedStateOf { subject.text.isNotBlank() && description.text.isNotBlank() } }
        val details = remember { IssueDetails() }
        val colors = MaterialTheme.colorScheme
        Column(
            modifier = Modifier.fillMaxWidth().imePadding()
                .verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StyledIconButton(hazeInput = HazeInput.Content, onClick = onDismiss) {
                    Icon(LocalIcons.current.Close, stringResource(R.string.contact_close), tint = colors.onSurface)
                }
                Text(
                    text = stringResource(R.string.email),
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    color = colors.onSurface
                )
                StyledIconButton(
                    hazeInput = HazeInput.Content,
                    materialButtonStyle = MaterialButtonStyle.Filled,
                    surfaceColor = if (ready) colors.primary else colors.surfaceContainerHigh,
                    enabled = ready,
                    onClick = {
                        if (ready && open(contactDraft(
                                subject.text.toString(), description.text.toString(), details.takeIf { includeDetails }
                            ))) {
                            subject.clearText()
                            description.clearText()
                            includeDetails = false
                            onDismiss()
                        }
                    }
                ) {
                    Icon(
                        LocalIcons.current.Send, stringResource(R.string.contact_open_draft),
                        tint = if (ready) colors.onPrimary else colors.onSurface.copy(alpha = 0.38f)
                    )
                }
            }

            Text(
                CONTACT_ADDRESS,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            StyledInputField(
                inputState = subject, focusRequester = remember { FocusRequester() },
                placeholder = stringResource(R.string.subject),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
            )
            StyledInputField(
                inputState = description, focusRequester = remember { FocusRequester() },
                placeholder = stringResource(R.string.describe_your_issue), singleLine = false
            )
            StyledToggle(
                label = stringResource(R.string.contact_include_details),
                description = details.emailPreview(),
                checked = includeDetails,
                onCheckedChange = { includeDetails = it }
            )
        }
    }
}
