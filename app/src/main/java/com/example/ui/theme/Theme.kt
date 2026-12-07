package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DispatchDarkColorScheme = darkColorScheme(
    primary = SignalAmber,
    onPrimary = SignalAmberDarkText,
    primaryContainer = Color(0xFF3B2B00),
    onPrimaryContainer = Color(0xFFFFDF99),
    secondary = RouteCyan,
    onSecondary = RouteCyanDarkText,
    secondaryContainer = Color(0xFF003647),
    onSecondaryContainer = Color(0xFFB3EEFF),
    tertiary = EmeraldSuccess,
    onTertiary = Color(0xFF00210E),
    tertiaryContainer = Color(0xFF0A381D),
    onTertiaryContainer = Color(0xFFA7F3D0),
    background = DeepSlate,
    onBackground = NewsprintIvory,
    surface = ElevatedDispatch,
    onSurface = NewsprintIvory,
    surfaceVariant = SurfaceContainerHighDark,
    onSurfaceVariant = MutedSteel,
    surfaceContainerLow = Color(0xFF0F1726),
    surfaceContainer = ElevatedDispatch,
    surfaceContainerHigh = SurfaceContainerHighDark,
    surfaceContainerHighest = SurfaceContainerHighestDark,
    outline = SubtleOutline,
    error = AlertCoral,
    onError = Color(0xFF2D0004)
)

private val DispatchLightColorScheme = lightColorScheme(
    primary = AmberLightPrimary,
    onPrimary = Color.White,
    secondary = CyanLightSecondary,
    onSecondary = Color.White,
    tertiary = Color(0xFF15803D),
    background = NewsprintLightBg,
    onBackground = DeepInk,
    surface = NewsprintLightSurface,
    onSurface = DeepInk,
    surfaceVariant = Color(0xFFE7E5E4),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626)
)

val PressRouteShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PressRouteTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DispatchDarkColorScheme else DispatchLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = PressRouteShapes,
        content = content
    )
}
