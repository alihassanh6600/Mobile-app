package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val AdminLightColorScheme = lightColorScheme(
    primary = AdminPrimary,
    onPrimary = Color.White,
    primaryContainer = AdminContainer,
    onPrimaryContainer = AdminOnContainer,
    secondary = SlateInk,
    onSecondary = Color.White,
    secondaryContainer = SoldSlateBg,
    onSecondaryContainer = SlateInk,
    tertiary = ProfitGreen,
    onTertiary = Color.White,
    tertiaryContainer = ProfitGreenBg,
    onTertiaryContainer = StaffOnContainer,
    background = CloudCanvas,
    onBackground = SlateInk,
    surface = CardWhite,
    onSurface = SlateInk,
    surfaceVariant = Color(0xFFEEF2F7),
    onSurfaceVariant = SlateMuted,
    outline = SlateBorder,
    outlineVariant = Color(0xFFEDF1F7),
    error = ErrorCrimson,
    onError = Color.White,
    errorContainer = ErrorCrimsonBg,
    onErrorContainer = Color(0xFF991B1B),
)

private val StaffLightColorScheme = lightColorScheme(
    primary = StaffPrimary,
    onPrimary = Color.White,
    primaryContainer = StaffContainer,
    onPrimaryContainer = StaffOnContainer,
    secondary = StaffHeader,
    onSecondary = Color.White,
    secondaryContainer = ProfitGreenBg,
    onSecondaryContainer = StaffOnContainer,
    tertiary = InfoSky,
    onTertiary = Color.White,
    tertiaryContainer = InfoSkyBg,
    onTertiaryContainer = Color(0xFF075985),
    background = Color(0xFFF3F8F6),
    onBackground = SlateInk,
    surface = CardWhite,
    onSurface = SlateInk,
    surfaceVariant = Color(0xFFE6F0EC),
    onSurfaceVariant = SlateMuted,
    outline = Color(0xFFD1E2DC),
    outlineVariant = Color(0xFFE4EFEA),
    error = ErrorCrimson,
    onError = Color.White,
    errorContainer = ErrorCrimsonBg,
    onErrorContainer = Color(0xFF991B1B),
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Immutable
data class PanelChrome(
    val headerBg: Color,
    val headerAccent: Color,
    val chipBg: Color,
    val chipFg: Color,
    val panelBadge: String,
    val isAdmin: Boolean,
)

val AdminChrome = PanelChrome(
    headerBg = AdminHeader,
    headerAccent = AdminAccentSoft,
    chipBg = AdminContainer,
    chipFg = AdminOnContainer,
    panelBadge = "ADMIN",
    isAdmin = true,
)

val StaffChrome = PanelChrome(
    headerBg = StaffHeader,
    headerAccent = StaffAccentSoft,
    chipBg = StaffContainer,
    chipFg = StaffOnContainer,
    panelBadge = "STAFF",
    isAdmin = false,
)

val LocalPanelChrome = staticCompositionLocalOf { AdminChrome }

@Composable
fun MobileShopTheme(
    isStaffPanel: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = if (isStaffPanel) StaffLightColorScheme else AdminLightColorScheme
    val chrome = if (isStaffPanel) StaffChrome else AdminChrome
    androidx.compose.runtime.CompositionLocalProvider(LocalPanelChrome provides chrome) {
        MaterialTheme(
            colorScheme = scheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
