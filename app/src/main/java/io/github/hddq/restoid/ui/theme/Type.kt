package io.github.hddq.restoid.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

private val BaselineTypography = Typography(fontFamily = FontFamily.Default)

/**
 * Material 3 Expressive typography scale with distinct Baseline and Emphasized tiers.
 *
 * Uses [FontFamily.Default] so the device's system UI typeface is preserved. Baseline styles
 * follow the calmer M3 defaults (`Normal` for Display/Headline/Title Large/Body, `Medium` for
 * Title Medium/Small and Labels), while Emphasized styles step up in weight so hero headers,
 * sheet titles, active states, and key metrics stand out clearly.
 */
val Typography = BaselineTypography.copy(
    displayLargeEmphasized = BaselineTypography.displayLargeEmphasized.copy(
        fontWeight = FontWeight.Bold
    ),
    displayMediumEmphasized = BaselineTypography.displayMediumEmphasized.copy(
        fontWeight = FontWeight.Bold
    ),
    displaySmallEmphasized = BaselineTypography.displaySmallEmphasized.copy(
        fontWeight = FontWeight.Bold
    ),
    headlineLargeEmphasized = BaselineTypography.headlineLargeEmphasized.copy(
        fontWeight = FontWeight.Bold
    ),
    headlineMediumEmphasized = BaselineTypography.headlineMediumEmphasized.copy(
        fontWeight = FontWeight.Bold
    ),
    headlineSmallEmphasized = BaselineTypography.headlineSmallEmphasized.copy(
        fontWeight = FontWeight.Bold
    ),
    titleLargeEmphasized = BaselineTypography.titleLargeEmphasized.copy(
        fontWeight = FontWeight.Bold
    ),
    bodyLargeEmphasized = BaselineTypography.bodyLargeEmphasized.copy(
        fontWeight = FontWeight.SemiBold
    ),
    bodyMediumEmphasized = BaselineTypography.bodyMediumEmphasized.copy(
        fontWeight = FontWeight.SemiBold
    ),
    bodySmallEmphasized = BaselineTypography.bodySmallEmphasized.copy(
        fontWeight = FontWeight.SemiBold
    )
)
