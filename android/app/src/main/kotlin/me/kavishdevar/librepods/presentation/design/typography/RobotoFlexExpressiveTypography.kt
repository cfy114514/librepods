package me.kavishdevar.librepods.presentation.design.typography

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import me.kavishdevar.librepods.R

private fun robotoFlex(weight: Int, grade: Int, width: Float = 100f, slant: Float = 0f) = FontFamily(
    Font(
        resId = R.font.roboto_flex,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.grade(grade),
            FontVariation.width(width),
            FontVariation.slant(slant)
        )
    )
)

private val display = robotoFlex(weight = 800, grade = 100)
private val displayEmphasized = robotoFlex(weight = 1000, grade = 150, width = 150f, slant = -2f)
private val body = FontFamily(Font(R.font.roboto_flex))
private val bodyEmphasized = robotoFlex(weight = 600, grade = 75, width = 130f)
private val label = robotoFlex(weight = 450, grade = 50)
private val labelEmphasized = robotoFlex(weight = 600, grade = 75, width = 140f)

val RobotoFlexExpressiveTypography = Typography().run {
    copy(
        titleSmall = titleSmall.copy(fontFamily = display),
        titleMedium = titleMedium.copy(fontFamily = display),
        titleLarge = titleLarge.copy(fontFamily = display),

        titleSmallEmphasized = titleSmallEmphasized.copy(fontFamily = displayEmphasized),
        titleMediumEmphasized = titleMediumEmphasized.copy(fontFamily = displayEmphasized),
        titleLargeEmphasized = titleLargeEmphasized.copy(fontFamily = displayEmphasized),

        displaySmall = displaySmall.copy(fontFamily = display),
        displayMedium = displayMedium.copy(fontFamily = display),
        displayLarge = displayLarge.copy(fontFamily = display),

        displaySmallEmphasized = displaySmallEmphasized.copy(fontFamily = displayEmphasized),
        displayMediumEmphasized = displayMediumEmphasized.copy(fontFamily = displayEmphasized),
        displayLargeEmphasized = displayLargeEmphasized.copy(fontFamily = displayEmphasized),

        bodySmall = bodySmall.copy(fontFamily = body),
        bodyMedium = bodyMedium.copy(fontFamily = body),
        bodyLarge = bodyLarge.copy(fontFamily = body),

        bodySmallEmphasized = bodySmallEmphasized.copy(fontFamily = bodyEmphasized),
        bodyMediumEmphasized = bodyMediumEmphasized.copy(fontFamily = bodyEmphasized),
        bodyLargeEmphasized = bodyLargeEmphasized.copy(fontFamily = bodyEmphasized),

        labelSmall = labelSmall.copy(fontFamily = label),
        labelMedium = labelMedium.copy(fontFamily = label),
        labelLarge = labelLarge.copy(fontFamily = label),

        labelSmallEmphasized = labelSmallEmphasized.copy(fontFamily = labelEmphasized),
        labelMediumEmphasized = labelMediumEmphasized.copy(fontFamily = labelEmphasized),
        labelLargeEmphasized = labelLargeEmphasized.copy(fontFamily = labelEmphasized)
    )
}
