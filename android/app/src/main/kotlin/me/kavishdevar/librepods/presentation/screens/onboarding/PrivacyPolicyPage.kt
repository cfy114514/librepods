package me.kavishdevar.librepods.presentation.screens.onboarding

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R

/** Health Connect and Settings open a read-only copy. Only setup requests consent. */
@Composable
internal fun PrivacyPolicyPage(onForward: (() -> Unit)? = null) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = R.string.privacy_updated) {
            Text(
                stringResource(R.string.privacy_updated),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        section(R.string.privacy_overview)
        paragraph(R.string.privacy_practices)
        paragraph(R.string.privacy_choices)

        section(R.string.privacy_audio_title)
        paragraph(R.string.privacy_audio_content)
        paragraph(R.string.privacy_recording_copy)
        paragraph(R.string.media_eq_privacy)
        section(R.string.privacy_local_title)
        paragraph(R.string.privacy_local_content)

        section(R.string.privacy_third_party)
        paragraph(R.string.privacy_channels)
        section(R.string.email, secondary = true)
        paragraph(R.string.privacy_email_form)
        paragraph(R.string.privacy_email_edit)
        section(R.string.discord, secondary = true)
        paragraph(R.string.privacy_discord_link)
        paragraph(R.string.privacy_discord_data)
        section(R.string.github_issues, secondary = true)
        paragraph(R.string.privacy_issue_form)
        item(key = R.string.privacy_issue_version) {
            Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PolicyText(R.string.privacy_issue_version)
                PolicyText(R.string.privacy_issue_device)
                PolicyText(R.string.privacy_issue_android)
                PolicyText(R.string.privacy_issue_source)
            }
        }
        paragraph(R.string.privacy_issue_send)

        section(R.string.privacy_payments)
        if (BuildConfig.PLAY_BUILD) {
            section(R.string.privacy_play, secondary = true)
            paragraph(R.string.privacy_play_payment)
            paragraph(R.string.privacy_play_details)
        } else {
            section(R.string.privacy_sponsors, secondary = true)
            paragraph(R.string.privacy_sponsor_payment)
            paragraph(R.string.privacy_sponsor_details)
        }

        section(R.string.contact)
        paragraph(R.string.privacy_contact_details)

        if (onForward != null) item(key = R.string.i_agree) {
            Button(
                onClick = onForward,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.i_agree), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private fun LazyListScope.section(@StringRes title: Int, secondary: Boolean = false) {
    item(key = title, contentType = "heading") {
        Text(
            stringResource(title),
            modifier = Modifier.fillMaxWidth().semantics { heading() },
            style = if (secondary) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun LazyListScope.paragraph(@StringRes text: Int) {
    item(key = text, contentType = "paragraph") { PolicyText(text) }
}

@Composable
private fun PolicyText(@StringRes text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
}
