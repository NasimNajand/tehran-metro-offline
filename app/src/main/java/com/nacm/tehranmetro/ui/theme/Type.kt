package com.nacm.tehranmetro.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Set of Material typography styles to start with
val Typography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    )

)

// The system sans-serif fallback shapes Persian without a network font dependency.
fun typographyForLanguage(persian: Boolean): Typography {
    if (!persian) return Typography
    fun TextStyle.persian() = copy(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp, lineHeight = (fontSize.value * 1.65f).sp)
    return Typography.copy(
        displayLarge = Typography.displayLarge.persian(), displayMedium = Typography.displayMedium.persian(), displaySmall = Typography.displaySmall.persian(),
        headlineLarge = Typography.headlineLarge.persian(), headlineMedium = Typography.headlineMedium.persian(), headlineSmall = Typography.headlineSmall.persian(),
        titleLarge = Typography.titleLarge.persian(), titleMedium = Typography.titleMedium.persian(), titleSmall = Typography.titleSmall.persian(),
        bodyLarge = Typography.bodyLarge.persian(), bodyMedium = Typography.bodyMedium.persian(), bodySmall = Typography.bodySmall.persian(),
        labelLarge = Typography.labelLarge.persian(), labelMedium = Typography.labelMedium.persian(), labelSmall = Typography.labelSmall.persian(),
    )
}
