/** TuiVoz theme tokens (light, dark, Catppuccin Mocha). */
package app.tuivoz.settings

import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import app.tuivoz.R

data class TuiVozColors(
    val headerBg: Color,
    val headerFg: Color,
    val navBg: Color,
    val navFg: Color,
    val navActive: Color,
    val accentText: Color,
    val chromePageBg: Color,
    val chromeDimmed: Color,
    val chromeFieldBg: Color,
    val chromeFieldFg: Color,
    val blockHeaderBg: Color,
    val blockHeaderHover: Color,
    val blockHeaderFg: Color,
    val link: Color,
    val linkHover: Color,
    val text: Color,
    val dimmed: Color,
    val dimmed2: Color,
    val pageBg: Color,
    val contentBg: Color,
    val contentBgAlt: Color,
    val border: Color,
    val borderFaint: Color,
    val quoteBg: Color,
    val quoteBorder: Color,
    val surface: Color,
    val surfaceSunken: Color,
    val surfaceRaised: Color,
    val surfaceHover: Color,
    val surfaceAccent: Color,
    val surfaceAccentHover: Color,
    val surfaceTint: Color,
    val surfaceCode: Color,
    val surfaceQuote: Color,
    val editorBg: Color,
    val editorMoreBg: Color,
    val editorSubmitBg: Color,
    val editorSubmitHover: Color,
    val editorButtonFg: Color,
    val unreadBg: Color,
    val unreadBgStrong: Color,
    val infoBg: Color,
    val dangerText: Color,
    val dangerBg: Color,
    val dangerBorder: Color,
    val successText: Color,
    val successBg: Color,
    val onDark: Color,
    val onAccent: Color,
    val chipFg: Color,
    val chipBg: Color,
    val footerBg: Color,
    val footerFg: Color,
    val nodeIcon: Color,
    val isDark: Boolean
)

private val LightColors = TuiVozColors(
    headerBg = Color(0xFF363D45), headerFg = Color(0xFFD1D4D6), navBg = Color(0xFF363D45), navFg = Color(0xFFD1D4D6),
    navActive = Color(0xFFFF6600), accentText = Color(0xFFA84300), chromePageBg = Color(0xFF373D43), chromeDimmed = Color(0xFFADB3BB),
    chromeFieldBg = Color(0xFFEFF0F0), chromeFieldFg = Color(0xFF202122), blockHeaderBg = Color(0xFF5C7099), blockHeaderHover = Color(0xFF4C5F83),
    blockHeaderFg = Color(0xFFF2F4F8), link = Color(0xFF23497B), linkHover = Color(0xFFA84300), text = Color(0xFF202122),
    dimmed = Color(0xFF606569), dimmed2 = Color(0xFF63686D), pageBg = Color(0xFF373D43), contentBg = Color(0xFFF4F5F5),
    contentBgAlt = Color(0xFFEEF0F1), border = Color(0xFFD5D8DB), borderFaint = Color(0xFFE2E5E8), quoteBg = Color(0xFFEAEAEB),
    quoteBorder = Color(0xFFFF944C), surface = Color(0xFFFFFFFF), surfaceSunken = Color(0xFFEFF0F0), surfaceRaised = Color(0xFFDFE2E4),
    surfaceHover = Color(0xFFF4F5F5), surfaceAccent = Color(0xFFDFE7F6), surfaceAccentHover = Color(0xFFCFDCF2), surfaceTint = Color(0xFFDCE3ED),
    surfaceCode = Color(0xFFEDF0F5), surfaceQuote = Color(0xFFEEF3F9), editorBg = Color(0xFFEFF0F0), editorMoreBg = Color(0xFFE7E8E9),
    editorSubmitBg = Color(0xFF407BC9), editorSubmitHover = Color(0xFF3569AD), editorButtonFg = Color(0xD9122640),
    unreadBg = Color(0xFFFFF8F2), unreadBgStrong = Color(0xFFFFF2E5), infoBg = Color(0xFFEEF3FB), dangerText = Color(0xFFA12626), dangerBg = Color(0xFFFDEAEA),
    dangerBorder = Color(0xFFE0B4B4), successText = Color(0xFF256B25), successBg = Color(0xFFEAF6EA), onDark = Color.White,
    onAccent = Color.White, chipFg = Color(0xFFE6E8EA), chipBg = Color(0xFF2B3138), footerBg = Color(0xFF102138),
    footerFg = Color(0xFFEBF1F9), nodeIcon = Color(0xFFA1A6AE), isDark = false
)

private val DarkColors = TuiVozColors(
    headerBg = Color(0xFF181A1B), headerFg = Color(0xFFD1D4D6), navBg = Color(0xFF181A1B), navFg = Color(0xFFD1D4D6),
    navActive = Color(0xFFFF6600), accentText = Color(0xFFFFB070), chromePageBg = Color(0xFF181A1B), chromeDimmed = Color(0xFFADB3BB),
    chromeFieldBg = Color(0xFFEFF0F0), chromeFieldFg = Color(0xFF202122), blockHeaderBg = Color(0xFF46536B), blockHeaderHover = Color(0xFF526180),
    blockHeaderFg = Color(0xFFE7EBF2), link = Color(0xFF8AB4F8), linkHover = Color(0xFFFFA04D), text = Color(0xFFE4E6EA),
    dimmed = Color(0xFF9AA1AB), dimmed2 = Color(0xFFA8B0BB), pageBg = Color(0xFF181A1B), contentBg = Color(0xFF202324),
    contentBgAlt = Color(0xFF252829), border = Color(0xFF3A424C), borderFaint = Color(0xFF333A43), quoteBg = Color(0xFF2A3038),
    quoteBorder = Color(0xFFFFB070), surface = Color(0xFF292D2E), surfaceSunken = Color(0xFF252829), surfaceRaised = Color(0xFF343839),
    surfaceHover = Color(0xFF303536), surfaceAccent = Color(0xFF343A3B), surfaceAccentHover = Color(0xFF414849), surfaceTint = Color(0xFF353B3C),
    surfaceCode = Color(0xFF25292A), surfaceQuote = Color(0xFF292E2F), editorBg = Color(0xFF1B1E1F), editorMoreBg = Color(0xFF17191A),
    editorSubmitBg = Color(0xFF407BC9), editorSubmitHover = Color(0xFF3569AD), editorButtonFg = Color(0xFFC8CED8),
    unreadBg = Color(0xFF33291F), unreadBgStrong = Color(0xFF3A2D20), infoBg = Color(0xFF253041), dangerText = Color(0xFFFF9A9A), dangerBg = Color(0xFF3A2426),
    dangerBorder = Color(0xFF6B3B3B), successText = Color(0xFF8FD48F), successBg = Color(0xFF23331F), onDark = Color.White,
    onAccent = Color(0xFF1B1F24), chipFg = Color(0xFFE6E8EA), chipBg = Color(0xFF333A44), footerBg = Color(0xFF102138),
    footerFg = Color(0xFFEBF1F9), nodeIcon = Color(0xFF7D8590), isDark = true
)

private val MochaColors = DarkColors.copy(
    headerBg = Color(0xFF11111B), navBg = Color(0xFF11111B), chromePageBg = Color(0xFF11111B),
    pageBg = Color(0xFF11111B), contentBg = Color(0xFF1E1E2E), contentBgAlt = Color(0xFF181825),
    blockHeaderBg = Color(0xFF89B4FA), blockHeaderHover = Color(0xFF74A8FC), blockHeaderFg = Color(0xFF11111B),
    link = Color(0xFF89B4FA), linkHover = Color(0xFFFAB387), accentText = Color(0xFFFAB387),
    text = Color(0xFFCDD6F4), dimmed = Color(0xFFA6ADC8), dimmed2 = Color(0xFFBAC2DE),
    border = Color(0xFF45475A), borderFaint = Color(0xFF313244), quoteBg = Color(0xFF313244),
    quoteBorder = Color(0xFFFAB387), surface = Color(0xFF313244), surfaceSunken = Color(0xFF181825),
    surfaceRaised = Color(0xFF45475A), surfaceHover = Color(0xFF3A3E58), surfaceAccent = Color(0xFF2A3450),
    surfaceAccentHover = Color(0xFF334062), surfaceTint = Color(0xFF3D4266), surfaceCode = Color(0xFF181825),
    surfaceQuote = Color(0xFF313244), editorBg = Color(0xFF11111B), editorMoreBg = Color(0xFF0D0D16),
    editorSubmitBg = Color(0xFF89B4FA), editorSubmitHover = Color(0xFF74A8FC), editorButtonFg = Color(0xFFBAC2DE),
    unreadBg = Color(0xFF3A3040), unreadBgStrong = Color(0xFF453642), infoBg = Color(0xFF27324A), dangerText = Color(0xFFF38BA8),
    dangerBg = Color(0xFF3A2430), dangerBorder = Color(0xFF6B3B50), successText = Color(0xFFA6E3A1),
    successBg = Color(0xFF23331F), chipFg = Color(0xFFCDD6F4), chipBg = Color(0xFF313244),
    onAccent = Color(0xFF11111B), nodeIcon = Color(0xFF9399B2), isDark = true
)

val LocalTuiVozColors = staticCompositionLocalOf { LightColors }
val LocalUiScale = staticCompositionLocalOf { 1f }
val LocalPostScale = staticCompositionLocalOf { 1f }
val LocalTuiVozFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Default }
val LocalTuiVozFontName = staticCompositionLocalOf { "be-vietnam" }

fun TuiVozColors.toMaterialScheme(): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = navActive,
        onPrimary = onDark,
        secondary = link,
        onSecondary = onDark,
        background = pageBg,
        onBackground = text,
        surface = contentBg,
        onSurface = text,
        surfaceVariant = surfaceRaised,
        onSurfaceVariant = dimmed,
        outline = border,
        outlineVariant = borderFaint,
        surfaceContainer = contentBg,
        surfaceContainerLow = contentBgAlt,
        surfaceContainerHigh = contentBg,
        surfaceContainerHighest = contentBg,
        surfaceContainerLowest = contentBg,
        error = dangerText,
        onError = onDark
    )
} else {
    lightColorScheme(
        primary = navActive,
        onPrimary = onDark,
        secondary = link,
        onSecondary = onDark,
        background = pageBg,
        onBackground = text,
        surface = contentBg,
        onSurface = text,
        surfaceVariant = surfaceRaised,
        onSurfaceVariant = dimmed,
        outline = border,
        outlineVariant = borderFaint,
        surfaceContainer = contentBg,
        surfaceContainerLow = contentBgAlt,
        surfaceContainerHigh = contentBg,
        surfaceContainerHighest = contentBg,
        surfaceContainerLowest = contentBg,
        error = dangerText,
        onError = onDark
    )
}

private val BeVietnamFamily = FontFamily(
    Font(R.font.be_vietnam_400, FontWeight.Normal, FontStyle.Normal)
)

private val BeVietnamProFamily = FontFamily(
    Font(R.font.be_vietnam_pro_400, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.be_vietnam_pro_500, FontWeight.Medium, FontStyle.Normal),
    Font(R.font.be_vietnam_pro_600, FontWeight.SemiBold, FontStyle.Normal),
    Font(R.font.be_vietnam_pro_italic_400, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.be_vietnam_pro_italic_600, FontWeight.SemiBold, FontStyle.Italic)
)

private val RobotoFamily = FontFamily(
    Font(R.font.roboto_400, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.roboto_500, FontWeight.Medium, FontStyle.Normal),
    Font(R.font.roboto_600, FontWeight.SemiBold, FontStyle.Normal)
)

private val CantarellFamily = FontFamily(
    Font(R.font.cantarell_400, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.cantarell_600, FontWeight.SemiBold, FontStyle.Normal)
)

private val SegoeUiFamily = FontFamily(
    Font(R.font.segoe_ui_400, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.segoe_ui_600, FontWeight.SemiBold, FontStyle.Normal),
    Font(R.font.segoe_ui_italic_400, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.segoe_ui_italic_600, FontWeight.SemiBold, FontStyle.Italic)
)

private val SfProDisplayFamily = FontFamily(
    Font(R.font.sf_pro_display_400, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.sf_pro_display_500, FontWeight.Medium, FontStyle.Normal),
    Font(R.font.sf_pro_display_600, FontWeight.SemiBold, FontStyle.Normal),
    Font(R.font.sf_pro_display_italic_400, FontWeight.Normal, FontStyle.Italic)
)

fun fontFamilyFor(name: String): FontFamily = when (name) {
    "roboto" -> RobotoFamily
    "cantarell" -> CantarellFamily
    "segoe-ui" -> SegoeUiFamily
    "sf-pro-display" -> SfProDisplayFamily
    "be-vietnam-pro" -> BeVietnamProFamily
    "be-vietnam" -> BeVietnamFamily
    "system" -> FontFamily.SansSerif
    else -> BeVietnamFamily
}

fun fontResIdFor(name: String): Int? = when (name) {
    "roboto" -> R.font.roboto_400
    "cantarell" -> R.font.cantarell_400
    "segoe-ui" -> R.font.segoe_ui_400
    "sf-pro-display" -> R.font.sf_pro_display_400
    "be-vietnam-pro" -> R.font.be_vietnam_pro_400
    "be-vietnam" -> R.font.be_vietnam_400
    else -> null
}

fun typefaceFor(context: Context, name: String): Typeface? =
    fontResIdFor(name)?.let { runCatching { ResourcesCompat.getFont(context, it) }.getOrNull() }

@Composable
fun TuiVozTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val palette = when (settings.theme) {
        "light" -> LightColors
        "dark" -> DarkColors
        "catppuccin-mocha" -> MochaColors
        else -> if (systemDark) DarkColors else LightColors
    }
    val family = fontFamilyFor(settings.font)
    val typography = Typography(
        bodyLarge = TextStyle(fontFamily = family, fontSize = 16.sp, lineHeight = 24.sp, color = palette.text),
        bodyMedium = TextStyle(fontFamily = family, fontSize = 14.sp, lineHeight = 21.sp, color = palette.text),
        bodySmall = TextStyle(fontFamily = family, fontSize = 12.sp, lineHeight = 18.sp, color = palette.dimmed),
        titleLarge = TextStyle(fontFamily = family, fontSize = 19.sp, fontWeight = FontWeight.Medium, color = palette.text),
        titleMedium = TextStyle(fontFamily = family, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.text),
        labelLarge = TextStyle(fontFamily = family, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.text),
        labelSmall = TextStyle(fontFamily = family, fontSize = 12.sp, color = palette.dimmed)
    )
    CompositionLocalProvider(
        LocalTuiVozColors provides palette,
        LocalUiScale provides (settings.uiSize / 100f),
        LocalPostScale provides (settings.postSize / 100f),
        LocalTuiVozFontFamily provides family,
        LocalTuiVozFontName provides settings.font
    ) {
        MaterialTheme(
            colorScheme = palette.toMaterialScheme(),
            typography = typography,
            content = content
        )
    }
}
