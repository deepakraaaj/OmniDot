package com.omnidot.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.omnidot.R

@OptIn(ExperimentalTextApi::class)
private fun nunito(weight: FontWeight) = Font(
    R.font.nunito, weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val Nunito = FontFamily(
    nunito(FontWeight.Light),
    nunito(FontWeight.Normal),
    nunito(FontWeight.SemiBold),
    nunito(FontWeight.Bold),
    nunito(FontWeight.ExtraBold),
)

private val Base = Typography()

val OmniTypography = Typography(
    displayLarge = Base.displayLarge.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
    displayMedium = Base.displayMedium.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
    displaySmall = Base.displaySmall.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
    headlineLarge = Base.headlineLarge.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
    headlineMedium = Base.headlineMedium.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
    headlineSmall = Base.headlineSmall.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
    titleLarge = Base.titleLarge.copy(fontFamily = Nunito, fontWeight = FontWeight.Bold),
    titleMedium = Base.titleMedium.copy(fontFamily = Nunito, fontWeight = FontWeight.Bold),
    titleSmall = Base.titleSmall.copy(fontFamily = Nunito, fontWeight = FontWeight.Bold),
    bodyLarge = Base.bodyLarge.copy(fontFamily = Nunito, fontWeight = FontWeight.Normal),
    bodyMedium = Base.bodyMedium.copy(fontFamily = Nunito, fontWeight = FontWeight.Normal),
    bodySmall = Base.bodySmall.copy(fontFamily = Nunito, fontWeight = FontWeight.Normal),
    labelLarge = Base.labelLarge.copy(fontFamily = Nunito, fontWeight = FontWeight.SemiBold),
    labelMedium = Base.labelMedium.copy(fontFamily = Nunito, fontWeight = FontWeight.SemiBold),
    labelSmall = Base.labelSmall.copy(fontFamily = Nunito, fontWeight = FontWeight.SemiBold),
)
