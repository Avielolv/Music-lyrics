package com.autolyrics.web

import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * V4 P1 — Arquitectura real de Design Tokens.
 * Primitivos -> semánticos -> componentes. Se proveen con
 * CompositionLocalProvider en AutoLyricsTheme y los componentes los
 * consumen vía LocalDesignTokens (antes: definiciones muertas).
 * Herencia: Global (Prefs) -> Pantalla (overrides por sección en
 * SectionProfiles) -> Componente (valores de componente aquí).
 */
data class PrimitiveTokens(
    val spaceXs: Dp = 4.dp, val spaceSm: Dp = 8.dp, val spaceMd: Dp = 16.dp,
    val spaceLg: Dp = 24.dp, val spaceXl: Dp = 32.dp,
    val radiusSm: Dp = 8.dp, val radiusMd: Dp = 16.dp, val radiusLg: Dp = 24.dp,
    val iconSm: Dp = 18.dp, val iconMd: Dp = 24.dp, val iconLg: Dp = 36.dp,
    val elevationCard: Dp = 2.dp, val elevationSheet: Dp = 8.dp,
    val alphaMuted: Float = 0.62f, val alphaGlass: Float = 0.78f,
)

data class SemanticTokens(
    val primary: Color, val secondary: Color, val accent: Color,
    val background: Color, val surface: Color, val card: Color,
    val button: Color, val text: Color, val icon: Color,
    val bar: Color, val border: Color,
    val gradientStart: Color, val gradientEnd: Color,
)

data class ComponentTokens(
    val cardRadius: Dp, val buttonRadius: Dp, val coverRadius: Dp,
    val controlSize: Dp, val controlSpacing: Dp, val progressHeight: Dp,
    val cardPadding: Dp, val screenPadding: Dp,
)

data class DesignTokens(
    val primitive: PrimitiveTokens = PrimitiveTokens(),
    val semantic: SemanticTokens,
    val component: ComponentTokens,
    val fontScale: Float,
    val fontWeight: Int,
    val letterSpacingEm: Float,
    val surfaceAlpha: Float,
    val animationSpeed: Float,
)

val LocalDesignTokens = compositionLocalOf<DesignTokens> {
    error("DesignTokens no provistos: envuelve con AutoLyricsTheme")
}

/** Roles semánticos editables por nivel de herencia. */
val TOKEN_ROLES = listOf(
    "primary", "secondary", "accent", "background", "surface", "card",
    "button", "text", "icon", "bar", "border", "gradientStart", "gradientEnd",
)
val TOKEN_SCREENS = listOf("Biblioteca", "Reproductor", "Letras", "Ajustes")
val TOKEN_COMPONENTS = listOf("Tarjetas", "Botones", "Barras", "MiniPlayer", "Controles")

private fun overridesMap(json: String, key: String): Map<String, Int> =
    runCatching {
        val o = JSONObject(json).optJSONObject(key) ?: return emptyMap()
        TOKEN_ROLES.mapNotNull { role ->
            if (o.has(role)) role to o.optInt(role) else null
        }.toMap()
    }.getOrDefault(emptyMap())

private fun withOverride(json: String, key: String, role: String, argb: Int?): String =
    runCatching {
        val root = runCatching { JSONObject(json) }.getOrDefault(JSONObject())
        val inner = root.optJSONObject(key) ?: JSONObject()
        if (argb == null) inner.remove(role) else inner.put(role, argb)
        if (inner.length() == 0) root.remove(key) else root.put(key, inner)
        root.toString()
    }.getOrDefault(json)

fun Prefs.screenOverrideArgb(screen: String, role: String): Int? =
    overridesMap(screenOverridesJson, screen)[role]
fun Prefs.componentOverrideArgb(component: String, role: String): Int? =
    overridesMap(componentOverridesJson, component)[role]
fun Prefs.withScreenOverride(screen: String, role: String, argb: Int?): Prefs =
    copy(screenOverridesJson = withOverride(screenOverridesJson, screen, role, argb))
fun Prefs.withComponentOverride(component: String, role: String, argb: Int?): Prefs =
    copy(componentOverridesJson = withOverride(componentOverridesJson, component, role, argb))
fun Prefs.resetScreenOverrides(screen: String): Prefs = copy(
    screenOverridesJson = runCatching {
        JSONObject(screenOverridesJson).apply { remove(screen) }.toString()
    }.getOrDefault("{}"),
)
fun Prefs.resetComponentOverrides(component: String): Prefs = copy(
    componentOverridesJson = runCatching {
        JSONObject(componentOverridesJson).apply { remove(component) }.toString()
    }.getOrDefault("{}"),
)

/**
 * Tokens derivados de Prefs con herencia Global -> Pantalla -> Componente:
 * el override de componente gana sobre el de pantalla, y este sobre el global.
 */
fun designTokensFrom(
    prefs: Prefs,
    screen: String? = null,
    component: String? = null,
): DesignTokens {
    val screenOv = screen?.let { overridesMap(prefs.screenOverridesJson, it) }.orEmpty()
    val compOv = component?.let { overridesMap(prefs.componentOverridesJson, it) }.orEmpty()
    fun role(name: String, global: Int): Color =
        Color(compOv[name] ?: screenOv[name] ?: global)
    val corner = when (prefs.cornerStyle) { 0 -> 0.dp; 2 -> 28.dp; else -> 12.dp }
    val button = when (prefs.buttonShape) { 1 -> 50.dp; 2 -> 4.dp; else -> 20.dp }
    return DesignTokens(
        semantic = SemanticTokens(
            primary = role("primary", prefs.themePrimary), secondary = role("secondary", prefs.themeSecondary),
            accent = role("accent", prefs.themeAccent), background = role("background", prefs.themeBackground),
            surface = role("surface", prefs.themeSurface), card = role("card", prefs.themeCard),
            button = role("button", prefs.themeButton), text = role("text", prefs.themeText),
            icon = role("icon", prefs.themeIcon), bar = role("bar", prefs.themeBar),
            border = role("border", prefs.themeBorder),
            gradientStart = role("gradientStart", prefs.gradientStart), gradientEnd = role("gradientEnd", prefs.gradientEnd),
        ),
        component = ComponentTokens(
            cardRadius = corner, buttonRadius = button,
            coverRadius = when (prefs.coverShape) { 1 -> 50.dp; 2 -> 0.dp; 3 -> 32.dp; else -> 16.dp },
            controlSize = when (prefs.controlSize) { 0 -> 44.dp; 2 -> 72.dp; else -> 56.dp },
            controlSpacing = prefs.controlSpacing.coerceIn(0, 32).dp,
            progressHeight = when (prefs.progressStyle) { 2 -> 3.dp; 1 -> 6.dp; else -> 5.dp },
            cardPadding = 16.dp, screenPadding = 16.dp,
        ),
        fontScale = prefs.fontScaleGlobal.coerceIn(0.8f, 1.4f),
        fontWeight = prefs.fontWeightGlobal.coerceIn(300, 800),
        letterSpacingEm = prefs.letterSpacingEm.coerceIn(-0.02f, 0.12f),
        surfaceAlpha = prefs.surfaceAlpha.coerceIn(0.4f, 1f),
        animationSpeed = prefs.animationSpeed.coerceIn(0.25f, 2.5f),
    )
}

/** Tema del Studio: modifica Prefs reales (roles semánticos completos). */
data class StudioTheme(val name: String, val apply: (Prefs) -> Prefs)

private fun theme(
    name: String, identity: Int, mode: ThemeMode,
    primary: Int, secondary: Int, accent: Int, bg: Int, surface: Int,
    card: Int, text: Int, border: Int, gradA: Int, gradB: Int,
    alpha: Float = 1f, corner: Int = 1,
) = StudioTheme(name) { p ->
    p.copy(
        identity = identity, themeMode = mode, useCustomTheme = true,
        themePrimary = primary, themeSecondary = secondary, themeAccent = accent,
        themeBackground = bg, themeSurface = surface, themeCard = card,
        themeButton = secondary, themeText = text, themeIcon = primary,
        themeBar = accent, themeBorder = border,
        gradientStart = gradA, gradientEnd = gradB,
        surfaceAlpha = alpha, cornerStyle = corner,
        visualizerColorArgb = accent, lyricsColorHighlight = accent,
    )
}

/** Los 10 temas iniciales del Studio de Diseño V4. */
val StudioThemes: List<StudioTheme> = listOf(
    theme("Midnight Hi-Fi", 1, ThemeMode.DARK, 0xFFFFB300.toInt(), 0xFF8D9EAE.toInt(), 0xFFFF5722.toInt(), 0xFF0D0F12.toInt(), 0xFF161A1F.toInt(), 0xFF21272F.toInt(), 0xFFE8EDF2.toInt(), 0xFF45525F.toInt(), 0xFF1A2027.toInt(), 0xFF0D0F12.toInt()),
    theme("Aurora Neon", 2, ThemeMode.DARK, 0xFF69F0AE.toInt(), 0xFF00BFA5.toInt(), 0xFF00E5FF.toInt(), 0xFF04140F.toInt(), 0xFF0A241B.toInt(), 0xFF123528.toInt(), 0xFFE0FFF2.toInt(), 0xFF1E5B47.toInt(), 0xFF06382A.toInt(), 0xFF04140F.toInt(), alpha = 0.9f),
    theme("Minimal Studio", 0, ThemeMode.LIGHT, 0xFF37474F.toInt(), 0xFF78909C.toInt(), 0xFF00897B.toInt(), 0xFFFAFAFA.toInt(), 0xFFFFFFFF.toInt(), 0xFFECEFF1.toInt(), 0xFF263238.toInt(), 0xFFB0BEC5.toInt(), 0xFFECEFF1.toInt(), 0xFFFAFAFA.toInt(), corner = 0),
    theme("Glass Premium", 2, ThemeMode.DARK, 0xFFB388FF.toInt(), 0xFF7C4DFF.toInt(), 0xFF00E5FF.toInt(), 0xFF120826.toInt(), 0xFF1E1238.toInt(), 0xFF28194A.toInt(), 0xFFF5F0FF.toInt(), 0xFF4A3670.toInt(), 0xFF311B92.toInt(), 0xFF120826.toInt(), alpha = 0.78f, corner = 2),
    theme("Cyberwave", 2, ThemeMode.DARK, 0xFFFF00E5.toInt(), 0xFF7C00FF.toInt(), 0xFF00F0FF.toInt(), 0xFF0B0018.toInt(), 0xFF18002E.toInt(), 0xFF240046.toInt(), 0xFFFFE6FB.toInt(), 0xFF5A189A.toInt(), 0xFF3C096C.toInt(), 0xFF0B0018.toInt(), alpha = 0.9f),
    theme("AMOLED Pure Black", 1, ThemeMode.AMOLED, 0xFFFFFFFF.toInt(), 0xFF9E9E9E.toInt(), 0xFF00E5FF.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF111111.toInt(), 0xFFFFFFFF.toInt(), 0xFF333333.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt()),
    theme("Retro Synthwave", 2, ThemeMode.DARK, 0xFFFF6EC7.toInt(), 0xFFFF9E00.toInt(), 0xFF00E5FF.toInt(), 0xFF1A0533.toInt(), 0xFF2A0A4A.toInt(), 0xFF3B1166.toInt(), 0xFFFFF0F8.toInt(), 0xFF7B2D8E.toInt(), 0xFF4A0E4E.toInt(), 0xFF1A0533.toInt()),
    theme("Cinematic Music", 0, ThemeMode.DARK, 0xFFE8DCC8.toInt(), 0xFFC9A86A.toInt(), 0xFF9C6644.toInt(), 0xFF171310.toInt(), 0xFF221C17.toInt(), 0xFF2E2620.toInt(), 0xFFF3EAD9.toInt(), 0xFF6B5B49.toInt(), 0xFF2E2620.toInt(), 0xFF171310.toInt()),
    theme("Ocean Deep", 2, ThemeMode.DARK, 0xFF40C4FF.toInt(), 0xFF0277BD.toInt(), 0xFF00E5FF.toInt(), 0xFF00121F.toInt(), 0xFF00263D.toInt(), 0xFF003A5C.toInt(), 0xFFE1F5FE.toInt(), 0xFF01579B.toInt(), 0xFF003A5C.toInt(), 0xFF00121F.toInt(), alpha = 0.92f),
    // Custom Studio: no pisa colores; activa tema propio para editar roles.
    StudioTheme("Custom Studio") { it.copy(useCustomTheme = true) },
)

/** Tema guardado por el usuario en el Studio (nombre + perfil JSON v4). */
data class SavedTheme(val name: String, val profileJson: String)

/**
 * Administración de temas del Studio: crear/guardar, duplicar, renombrar,
 * eliminar. Exportar/importar reutiliza el perfil JSON validado de Data.kt.
 * Persistencia en SharedPreferences propio, esquema versionado.
 */
class SavedThemeStore(context: Context) {
    private val sp = context.getSharedPreferences("studio_themes", Context.MODE_PRIVATE)

    fun load(): List<SavedTheme> = runCatching {
        val arr = JSONArray(sp.getString(KEY, "[]"))
        (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let {
                SavedTheme(it.optString("name"), it.optString("profile"))
                    .takeIf { t -> t.name.isNotBlank() && t.profileJson.isNotBlank() }
            }
        }
    }.getOrDefault(emptyList())

    fun save(themes: List<SavedTheme>) {
        val arr = JSONArray()
        themes.forEach { arr.put(JSONObject().put("name", it.name).put("profile", it.profileJson)) }
        sp.edit().putString(KEY, arr.toString()).putInt("schema", 1).apply()
    }

    companion object { private const val KEY = "themes_v1" }
}

/** Exportación de un tema guardado como archivo JSON validado. */
fun SavedTheme.toExportJson(): String = JSONObject()
    .put("app", "Music-lyrics").put("kind", "studio-theme")
    .put("schema", 1).put("name", name)
    .put("profile", JSONObject(profileJson)).toString(2)

/** Importación validada: app/kind/esquema y perfil Music-lyrics v<=4. */
fun parseSavedThemeExport(raw: String): SavedTheme? = runCatching {
    val o = JSONObject(raw.trim())
    require(o.optString("app") == "Music-lyrics") { "Tema de otra app" }
    require(o.optString("kind") == "studio-theme") { "No es un tema del Studio" }
    require(o.optInt("schema", 1) in 1..1) { "Esquema de tema no soportado" }
    val name = o.optString("name").trim()
    require(name.isNotBlank()) { "Tema sin nombre" }
    val profile = o.getJSONObject("profile")
    require(profile.optString("app", "Music-lyrics") == "Music-lyrics")
    require(profile.optInt("schema", profile.optInt("version", 1)) in 1..4)
    SavedTheme(name, profile.toString())
}.getOrNull()
