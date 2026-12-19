package me.kavishdevar.librepods.presentation.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import java.util.concurrent.TimeUnit

@Composable
internal fun PremiumExpiryBanner(timeUntilExpiry: Long) {
    if (timeUntilExpiry <= 0) return
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .background(Color(0xFF32829B), RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .clickable {
                context.composeSupportEmail(
                    "billing@kavish.xyz", "LibrePods Play billing error",
                    "Please enter your GitHub username to restore your premium access:\n\nGitHub username: "
                )
            }
    ) {
        Text(
            text = stringResource(
                R.string.play_foss_premium_banner, maxOf(1, TimeUnit.MILLISECONDS.toDays(timeUntilExpiry).toInt())
            ),
            modifier = Modifier
                .padding(16.dp),
            style = TextStyle(
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                fontFamily = sfProFamily
            )
        )
    }
}

internal fun Context.composeSupportEmail(address: String, subject: String, body: String) {
    startActivity(Intent(Intent.ACTION_SENDTO, "mailto:".toUri()).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(address))
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    })
}
