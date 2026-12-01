/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.tooling.preview.Devices.PIXEL_9_PRO_XL
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.R

val sfProFamily = FontFamily(Font(R.font.sf_pro))

private fun TextStyle.apple(size: TextUnit = fontSize, height: TextUnit = lineHeight, weight: FontWeight? = fontWeight) =
    copy(fontFamily = sfProFamily, fontSize = size, lineHeight = height, fontWeight = weight)

val AppleTypography = Typography().run {
    copy(
        displayLarge = displayLarge.apple(),
        displayMedium = displayMedium.apple(),
        displaySmall = displaySmall.apple(),
        headlineLarge = headlineLarge.apple(),
        headlineMedium = headlineMedium.apple(),
        headlineSmall = headlineSmall.apple(),
        titleLarge = titleLarge.apple(),
        titleMedium = titleMedium.apple(),
        titleSmall = titleSmall.apple(),
        bodyLarge = bodyLarge.apple(),
        bodyMedium = bodyMedium.apple(16.sp),
        bodySmall = bodySmall.apple(14.sp, height = 18.sp),
        labelLarge = labelLarge.apple(),
        labelMedium = labelMedium.apple(16.sp),
        labelMediumEmphasized = labelMediumEmphasized.apple(16.sp, weight = FontWeight.Bold),
        labelSmallEmphasized = labelSmallEmphasized.apple(14.sp, weight = FontWeight.Bold)
    )
}

val provider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs
)

private fun robotoFlex(
    wght: Float = 400f,
    slnt: Float = 0f,
    grad: Float = 0f,
    wdth: Float = 100f,
    xtra: Float = 468f,
    xopq: Float = 96f,
    yopq: Float = 79f,
) = FontFamily(
    androidx.compose.ui.text.googlefonts.Font(
//    Font(
//        resId = R.font.roboto_flex,
        googleFont = GoogleFont("Roboto Flex"),
        fontProvider = provider,
        variationSettings = FontVariation.Settings(
            FontVariation.Setting("wght", wght),
            FontVariation.Setting("wdth", wdth),
            FontVariation.Setting("slnt", slnt),
            FontVariation.Setting("grad", grad),
            FontVariation.Setting("xtra", xtra),
            FontVariation.Setting("xopq", xopq),
            FontVariation.Setting("yopq", yopq),
        )
    )
)

val display = robotoFlex(
    wght = 800f,
    grad = 100f,
    wdth = 100f
)

val displayEmphasized = robotoFlex(
    wght = 1000f,
    slnt = -2f,
    grad = 150f,
    wdth = 150f,
)

val body = robotoFlex()

val bodyEmphasized = robotoFlex(
    wght = 600f,
    wdth = 130f,
    grad = 75f,
)

val label = robotoFlex(
    wght = 450f,
    grad = 50f
)

val labelEmphasized = robotoFlex(
    wght = 600f,
    wdth = 140f,
    grad = 75f
)


private fun TextStyle.sized(family: FontFamily, size: Int, height: Int) =
    copy(fontFamily = family, fontSize = size.sp, lineHeight = height.sp)

val MaterialTypography = Typography().run {
    copy(
        titleSmall = titleSmall.sized(display, 24, 30),
        titleMedium = titleMedium.sized(display, 28, 32),
        titleLarge = titleLarge.sized(display, 32, 36),
        titleSmallEmphasized = titleSmallEmphasized.sized(display, 24, 30),
        titleMediumEmphasized = titleMediumEmphasized.sized(displayEmphasized, 28, 32),
        titleLargeEmphasized = titleLargeEmphasized.sized(displayEmphasized, 32, 36),
        displaySmall = displaySmall.sized(display, 32, 36),
        displayMedium = displayMedium.sized(display, 36, 40),
        displayLarge = displayLarge.sized(display, 40, 44),
        displaySmallEmphasized = displaySmallEmphasized.sized(displayEmphasized, 38, 42),
        displayMediumEmphasized = displayMediumEmphasized.sized(displayEmphasized, 42, 48),
        displayLargeEmphasized = displayLargeEmphasized.sized(displayEmphasized, 48, 52),
        bodySmall = bodySmall.sized(body, 14, 20),
        bodyMedium = bodyMedium.sized(body, 16, 24),
        bodyLarge = bodyLarge.sized(body, 18, 28),
        bodySmallEmphasized = bodySmallEmphasized.sized(bodyEmphasized, 14, 20),
        bodyMediumEmphasized = bodyMediumEmphasized.sized(bodyEmphasized, 16, 24),
        bodyLargeEmphasized = bodyLargeEmphasized.sized(bodyEmphasized, 18, 28),
        labelSmall = labelSmall.sized(label, 14, 18),
        labelMedium = labelMedium.sized(label, 16, 20),
        labelLarge = labelLarge.sized(label, 18, 22),
        labelSmallEmphasized = labelSmallEmphasized.sized(labelEmphasized, 14, 18),
        labelMediumEmphasized = labelMediumEmphasized.sized(labelEmphasized, 16, 20),
        labelLargeEmphasized = labelLargeEmphasized.sized(labelEmphasized, 18, 22),
    )
}

@Preview(
    name = "Typography Showcase",
    showBackground = true,
    device = PIXEL_9_PRO_XL
)
@Composable
private fun TypographyPreview() {
    LibrePodsTheme(m3eEnabled = true) {
        val typography = MaterialTheme.typography
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(28.dp))
                .padding(24.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Display Large", style = typography.displayLarge)
                Text("Display Large Emphasized", style = typography.displayLargeEmphasized)
                Text("Display Medium", style = typography.displayMedium)
                Text("Display Medium Emphasized", style = typography.displayMediumEmphasized)
                Text("Display Small", style = typography.displaySmall)
                Text("Display Small Emphasized", style = typography.displaySmallEmphasized)
                HorizontalDivider()

                Text("Body Large", style = typography.bodyLarge)
                Text("Body Large Emphasized", style = typography.bodyLargeEmphasized)
                Text("Body Medium", style = typography.bodyMedium)
                Text("Body Medium Emphasized", style = typography.bodyMediumEmphasized)
                Text("Body Small", style = typography.bodySmall)
                Text("Body Small Emphasized", style = typography.bodySmallEmphasized)
                HorizontalDivider()

                Text("Label Large", style = typography.labelLarge)
                Text("Label Large Emphasized", style = typography.labelLargeEmphasized)
                Text("Label Medium", style = typography.labelMedium)
                Text("Label Medium Emphasized", style = typography.labelMediumEmphasized)
                Text("Label Small", style = typography.labelSmall)
                Text("Label Small Emphasized", style = typography.labelSmallEmphasized)
            }
        }
    }
}
