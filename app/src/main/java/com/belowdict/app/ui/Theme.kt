package com.belowdict.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.belowdict.app.App
import java.util.Locale

data class Accent(val nameJa: String, val nameEn: String, val color: Color)

val Accents = listOf(
    Accent("青緑", "Teal", Color(0xFF4FD1C5)),
    Accent("青", "Blue", Color(0xFF64B5F6)),
    Accent("紫", "Purple", Color(0xFFB39DDB)),
    Accent("桜", "Sakura", Color(0xFFF48FB1)),
    Accent("橙", "Orange", Color(0xFFFFB74D)),
    Accent("緑", "Green", Color(0xFF81C784)),
    Accent("赤", "Red", Color(0xFFE57373)),
    Accent("金", "Gold", Color(0xFFE6C35C)),
)

/** One-tap combinations of theme and accent (and text size, if the preset sets one) (設定 → 表示 → プリセット). */
data class StylePreset(val nameJa: String, val nameEn: String, val themeMode: String, val accent: Int, val fontScale: Float? = null)

val StylePresets = listOf(
    StylePreset("標準ダーク", "Default dark", "dark", 0),
    StylePreset("設計図ライト", "Mock-up light", "light", 0),
    StylePreset("深夜（有機EL）", "AMOLED night", "black", 2),
    StylePreset("桜", "Sakura", "light", 3),
    StylePreset("抹茶", "Matcha", "dark", 5),
    StylePreset("海", "Ocean", "dark", 1),
    StylePreset("夕焼け", "Sunset", "black", 4),
    StylePreset("レトロゲーム", "Retro game", "black", 7),
    StylePreset("紅葉", "Autumn", "light", 6),
    StylePreset("見やすさ重視", "High readability", "black", 7, 1.2f),
)

fun StylePreset.isActive(): Boolean {
    val s = App.settings
    return s.themeMode == themeMode && s.accent == accent && (fontScale == null || kotlin.math.abs(s.fontScale - fontScale) < 0.01f)
}

fun StylePreset.apply() {
    val s = App.settings
    s.themeMode = themeMode; s.accent = accent
    if (fontScale != null) {
        // remember the user's own size the first time a sizing preset (High readability) is applied
        if (s.fontScaleBeforePreset < 0f) s.fontScaleBeforePreset = s.fontScale
        s.fontScale = fontScale
    } else if (s.fontScaleBeforePreset >= 0f) {
        // leaving a sizing preset: go back to the size from before it
        s.fontScale = s.fontScaleBeforePreset
        s.fontScaleBeforePreset = -1f
    } else if (StylePresets.any { p -> p.fontScale != null && kotlin.math.abs(p.fontScale - s.fontScale) < 0.01f }) {
        // size still set by a sizing preset from an older version (nothing saved): back to normal
        s.fontScale = 1.0f
    }
}

/** Extra colours not covered by Material roles. */
data class Extra(val commonTag: Color, val jlptTag: Color, val wkTag: Color, val dim: Color, val panel: Color, val selected: Color, val border: Color)

var currentExtra = Extra(Color(0xFF8BC34A), Color(0xFF5C8DBF), Color(0xFFA35FC5), Color(0xFF8A949E), Color(0xFF262C33), Color(0xFF5F7482), Color(0xFF46525C))

fun isJapaneseUi(): Boolean = App.settings.uiLanguage == "ja"

/** English UI, but the side panel tabs and the search bar stay Japanese (the default). */
val StringsMixed: Strings = StringsEn.copy(
    tabDict = StringsJa.tabDict, tabKanji = StringsJa.tabKanji, tabReader = StringsJa.tabReader, tabTranslate = StringsJa.tabTranslate,
    tabHistory = StringsJa.tabHistory, tabAi = StringsJa.tabAi, tabSettings = StringsJa.tabSettings,
    searchHint = StringsJa.searchHint, search = StringsJa.search, clear = StringsJa.clear,
)

fun currentStrings(): Strings = when (App.settings.uiLanguage) {
    "ja" -> StringsJa
    "en" -> StringsEn
    else -> StringsMixed
}

@Composable
fun L(ja: String, en: String): String = if (LocalStrings.current === StringsJa) ja else en

@Composable
fun BelowDictTheme(content: @Composable () -> Unit) {
    val s = App.settings
    val dark = when (s.themeMode) { "light" -> false; "system" -> isSystemInDarkTheme(); else -> true }
    val black = s.themeMode == "black"
    val accent = Accents.getOrElse(s.accent) { Accents[0] }.color
    val scheme: ColorScheme = if (dark) darkColorScheme(
        primary = accent,
        onPrimary = Color(0xFF0E1A1C),
        secondary = accent,
        background = if (black) Color.Black else Color(0xFF1E2328),
        onBackground = Color(0xFFE6EDF3),
        surface = if (black) Color(0xFF0B0D0F) else Color(0xFF262C33),
        onSurface = Color(0xFFE6EDF3),
        surfaceVariant = if (black) Color(0xFF15191D) else Color(0xFF2E363E),
        onSurfaceVariant = Color(0xFFB0BCC6),
        outline = if (black) Color(0xFF333B42) else Color(0xFF46525C),
        error = Color(0xFFEF9A9A),
    ) else lightColorScheme(
        primary = Color(
            (accent.red * 0.62f), (accent.green * 0.62f), (accent.blue * 0.62f)
        ),
        onPrimary = Color.White,
        secondary = accent,
        background = Color(0xFFEFEFEF),
        onBackground = Color(0xFF2B2F33),
        surface = Color(0xFFF7F7F7),
        onSurface = Color(0xFF2B2F33),
        surfaceVariant = Color(0xFFE2E5E8),
        onSurfaceVariant = Color(0xFF5A646C),
        outline = Color(0xFF9AA3AA),
    )
    currentExtra = if (dark) Extra(
        commonTag = Color(0xFF8BC34A), jlptTag = Color(0xFF5C8DBF), wkTag = Color(0xFFA35FC5), dim = Color(0xFF7E8992),
        panel = scheme.surface, selected = if (black) Color(0xFF2A3640) else Color(0xFF5F7482), border = scheme.outline
    ) else Extra(
        commonTag = Color(0xFF6A9F2E), jlptTag = Color(0xFF3F6E9E), wkTag = Color(0xFF8A44AE), dim = Color(0xFF9AA3AA),
        panel = Color(0xFFF2F2F2), selected = Color(0xFF7A909C), border = Color(0xFF8E979E)
    )
    val strings = currentStrings()
    val d = LocalDensity.current
    CompositionLocalProvider(
        LocalStrings provides strings,
        LocalDensity provides Density(d.density, d.fontScale * s.fontScale),
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
