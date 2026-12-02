package com.argental.finance.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalFinancialSemanticColors = staticCompositionLocalOf { LightFinancialSemanticColors }

object ArgentalTheme {
    val semanticColors: FinancialSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalFinancialSemanticColors.current
}

@Composable
fun ArgentalTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ArgentalDarkColorScheme else ArgentalLightColorScheme
    val semanticColors = if (darkTheme) DarkFinancialSemanticColors else LightFinancialSemanticColors

    CompositionLocalProvider(LocalFinancialSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ArgentalTypography,
            shapes = ArgentalShapes,
            content = content
        )
    }
}
