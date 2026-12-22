package me.kavishdevar.librepods.presentation.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem

// Query parameters reach GitHub when the browser opens, even if the user never submits the issue.
internal data class IssueDetails(
    val version: String = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
    val device: String = "${Build.MANUFACTURER} ${Build.MODEL}",
    val android: String = "${Build.ID} (${Build.DISPLAY})",
    val source: String = when {
        BuildConfig.PLAY_BUILD -> "Play"
        BuildConfig.DEBUG -> "Built from source"
        else -> "GitHub"
    }
)

internal fun issueForm(details: IssueDetails? = null): Uri {
    val uri = "https://github.com/kavishdevar/librepods/issues/new".toUri().buildUpon()
        .appendQueryParameter("template", "01-bug-report-android.yml")
    if (details != null) {
        uri.appendQueryParameter("app-source", details.source)
            .appendQueryParameter("app-version", details.version)
            .appendQueryParameter("device", details.device)
            .appendQueryParameter("android-version", details.android)
    }
    return uri.build()
}

@Composable
internal fun IssueFormChoices(onOpen: (Uri) -> Unit, onCancel: () -> Unit) {
    val details = IssueDetails()
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.github_issues), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.privacy_issue_send), style = MaterialTheme.typography.bodyMedium)
        StyledList {
            styledListItem(
                contentText = stringResource(R.string.issue_open_blank),
                onClick = { onOpen(issueForm()) }
            )
            styledListItem(
                contentText = stringResource(R.string.issue_include_details),
                supportingText = "${details.device}\n${details.android}\n${details.version} · ${details.source}",
                orientation = StyledListItemOrientation.Vertical,
                onClick = { onOpen(issueForm(details)) }
            )
            styledListItem(contentText = stringResource(R.string.cancel), onClick = onCancel)
        }
    }
}

internal fun Context.openContactIntent(intent: Intent, failureMessage: Int): Boolean {
    return try {
        startActivity(intent)
        true
    } catch (_: RuntimeException) {
        Toast.makeText(this, failureMessage, Toast.LENGTH_LONG).show()
        false
    }
}
