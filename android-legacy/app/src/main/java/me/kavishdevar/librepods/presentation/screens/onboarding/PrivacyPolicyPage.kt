package me.kavishdevar.librepods.presentation.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R

@Composable
fun PrivacyPolicyPage(
    onForward: () -> Unit
) {
    val typography = MaterialTheme.typography
    OnboardingPage {
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Last updated: 20 June 2026",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        PolicySection("Overview", typography.titleLarge,
            "LibrePods does not collect, store, sell, or share personal information for advertising, analytics, tracking, or profiling purposes. The app does not include analytics, crash reporting, telemetry, advertising SDKs, or tracking services.",
            "All information remains on your device unless you explicitly choose to contact me, create a GitHub issue from the app, or make a purchase or sponsorship through a third-party platform."
        )

        PolicySection("Third Party Services", typography.titleLarge,
            "LibrePods provides several ways to contact me, including email, Discord, and GitHub Issues."
        )

        PolicySection("Email", typography.titleMedium,
            "If you contact me by email, I receive your email address and any information you choose to include in your message. When using the contact form within LibrePods, your email client will open with a pre-filled email address, the subject line and body that you fill out. The body will also include LibrePods version information and device information to help with troubleshooting.",
            "You can edit or remove any of this information before sending the email."
        )

        PolicySection("Discord", typography.titleMedium,
            "The app provides a link to the LibrePods Discord server. If you choose to join the Discord server, you will be subject to Discord's privacy policy.",
            "I do not receive any information about you from Discord other than what is publicly visible in the Discord server, such as your username, joining date, common servers, and any messages or content you post in the server, unless you choose to share it with me in the Discord server."
        )

        PolicySection("GitHub Issues", typography.titleMedium,
            "When creating a GitHub issue through LibrePods, the app will pre-fill the issue form with:"
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(start = 8.dp)
        ) {
            Paragraph("• LibrePods version name and version code")
            Paragraph("• Device manufacturer and model")
            Paragraph("• Android build information")
            Paragraph("• Installation source (Google Play or GitHub)")
        }

        Paragraph("This information helps diagnose bugs and provide support. No information is sent automatically. The information is only submitted if you choose to create the GitHub issue.")

        Text("Payments", style = typography.titleLarge)

        if (BuildConfig.PLAY_BUILD) {
            PolicySection("Google Play", typography.titleMedium,
                "When using the version available on Google Play, purchases are processed by Google Play.",
                "LibrePods verifies the purchase with Google Play on-device, not with a remote server that I control. I do not receive any information about you or your purchase from Google Play. Payment processing is handled entirely by Google Play, and I do not have access to any of your payment information."
            )
        } else {
            PolicySection("GitHub Sponsors", typography.titleMedium,
                "When using the FOSS version available on GitHub, the upgrade button links to GitHub Sponsors. If you choose to sponsor LibrePods, your sponsorship is processed by GitHub.",
                "Your username and country/region are shared with me when you sponsor LibrePods. Depending on your GitHub Sponsors privacy settings, I may also receive your email address."
            )
        }

        PolicySection("Contact", typography.titleLarge,
            "If you have questions about this privacy policy, please contact me via email at privacy@kavish.xyz."
        )

        Button(
            onClick = onForward,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.i_agree),
                style = MaterialTheme.typography.labelMediumEmphasized
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun PolicySection(title: String, style: TextStyle, vararg paragraphs: String) {
    Text(title, style = style)
    paragraphs.forEach { Paragraph(it) }
}

@Composable
private fun Paragraph(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)
