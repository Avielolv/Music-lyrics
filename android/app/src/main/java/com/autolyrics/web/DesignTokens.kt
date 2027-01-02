package com.autolyrics.web

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
    val playControlSize: Dp = 76.dp, val iconCircleSize: Dp = 44.dp,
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
val TOKEN_COMPONENTS = listOf("Tarjetas", "Botones", "Barras", "MiniPlayer", "Controles", "Titulo", "Artista")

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
        Color(resolveRoleArgb(global, screenOv[name], compOv[name]))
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
            playControlSize = when (prefs.controlSize) { 0 -> 60.dp; 2 -> 92.dp; else -> 76.dp },
            iconCircleSize = when (prefs.controlSize) { 0 -> 40.dp; 2 -> 52.dp; else -> 44.dp },
        ),
        fontScale = prefs.fontScaleGlobal.coerceIn(0.8f, 1.4f),
        fontWeight = prefs.fontWeightGlobal.coerceIn(300, 800),
        letterSpacingEm = prefs.letterSpacingEm.coerceIn(-0.02f, 0.12f),
        surfaceAlpha = prefs.surfaceAlpha.coerceIn(0.4f, 1f),
        animationSpeed = prefs.animationSpeed.coerceIn(0.25f, 2.5f),
    )
}

/** Nombres canónicos de pantalla/componente para la herencia de tokens. */
object TokenScreen {
    const val BIBLIOTECA = "Biblioteca"
    const val REPRODUCTOR = "Reproductor"
    const val LETRAS = "Letras"
    const val AJUSTES = "Ajustes"
}
object TokenComponent {
    const val TARJETAS = "Tarjetas"
    const val BOTONES = "Botones"
    const val BARRAS = "Barras"
    const val MINI_PLAYER = "MiniPlayer"
    const val CONTROLES = "Controles"
    // Bloque 2: color de título/artista del reproductor (rol "text").
    const val TITULO = "Titulo"
    const val ARTISTA = "Artista"
}

/** Resolución pura de un rol: componente > pantalla > global. */
fun resolveRoleArgb(global: Int, screen: Int?, component: Int?): Int =
    component ?: screen ?: global

/** ARGB legible (negro/blanco) sobre un fondo, por luminancia relativa. */
fun readableOnArgb(argb: Int): Int {
    fun lin(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }
    val lum = 0.2126 * lin((argb shr 16) and 0xFF) +
        0.7152 * lin((argb shr 8) and 0xFF) + 0.0722 * lin(argb and 0xFF)
    return if (lum > 0.35) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
}

/** Derivados de componente usados por las pantallas reales. */
val DesignTokens.mutedText: Color get() = semantic.text.copy(alpha = primitive.alphaMuted)
val DesignTokens.glassCard: Color get() = semantic.card.copy(alpha = surfaceAlpha)
val DesignTokens.accentRing: Color get() = semantic.accent.copy(alpha = 0.5f)
val DesignTokens.onPrimary: Color
    get() = Color(readableOnArgb(semantic.primary.toArgb()))

/**
 * Provee tokens con herencia Global -> Pantalla -> Componente a una
 * pantalla real. Las pantallas leen LocalDesignTokens; los overrides
 * JSON del Studio (screenOverridesJson/componentOverridesJson) mandan.
 */
@Composable
fun ProvideScreenTokens(
    prefs: Prefs,
    screen: String,
    component: String? = null,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalDesignTokens provides designTokensFrom(prefs, screen, component),
        content = content,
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
    // Ref: editor oscuro con acento lima + paneles flotantes.
    theme("Midnight Hi-Fi", 1, ThemeMode.DARK, 0xFFD4F542.toInt(), 0xFF9AA3AD.toInt(), 0xFFD4F542.toInt(), 0xFF0B0D0F.toInt(), 0xFF15181C.toInt(), 0xFF1C2026.toInt(), 0xFFF2F5F7.toInt(), 0xFF333A42.toInt(), 0xFF1A2010.toInt(), 0xFF0B0D0F.toInt()),
    // Ref: Nature (crema/rosa/menta/naranja).
    theme("Aurora Neon", 2, ThemeMode.DARK, 0xFF7FD1B9.toInt(), 0xFFF2A65A.toInt(), 0xFF5EEAD4.toInt(), 0xFF0C1714.toInt(), 0xFF14231E.toInt(), 0xFF1B2F28.toInt(), 0xFFF3EDE2.toInt(), 0xFF33544A.toInt(), 0xFF123B2E.toInt(), 0xFF0C1714.toInt(), alpha = 0.92f),
    theme("Minimal Studio", 0, ThemeMode.LIGHT, 0xFF37474F.toInt(), 0xFF78909C.toInt(), 0xFF00897B.toInt(), 0xFFFAFAFA.toInt(), 0xFFFFFFFF.toInt(), 0xFFECEFF1.toInt(), 0xFF263238.toInt(), 0xFFB0BEC5.toInt(), 0xFFECEFF1.toInt(), 0xFFFAFAFA.toInt(), corner = 0),
    // Ref: biblioteca/reproductor/EQ oscuros con acento rosa-magenta, glass.
    theme("Glass Premium", 2, ThemeMode.DARK, 0xFFFF2E88.toInt(), 0xFFB388FF.toInt(), 0xFFFF2E88.toInt(), 0xFF0D0F16.toInt(), 0xFF161A26.toInt(), 0xFF1E2436.toInt(), 0xFFF5F0FF.toInt(), 0xFF3A2A4A.toInt(), 0xFF2A1030.toInt(), 0xFF0D0F16.toInt(), alpha = 0.78f, corner = 2),
    // Ref: morado/naranja con degradados y knobs grandes.
    theme("Cyberwave", 2, ThemeMode.DARK, 0xFFB14BF4.toInt(), 0xFF7C00FF.toInt(), 0xFFFF7A1A.toInt(), 0xFF160A2E.toInt(), 0xFF211040.toInt(), 0xFF2B1652.toInt(), 0xFFFFF0F8.toInt(), 0xFF5A2A8E.toInt(), 0xFF4A0E6E.toInt(), 0xFF2E0A3E.toInt(), alpha = 0.92f),
    // Ref: negro puro con rojo-naranja.
    theme("AMOLED Pure Black", 1, ThemeMode.AMOLED, 0xFFFF3D00.toInt(), 0xFF9E9E9E.toInt(), 0xFFFF6D00.toInt(), 0xFF000000.toInt(), 0xFF050505.toInt(), 0xFF111111.toInt(), 0xFFFFFFFF.toInt(), 0xFF3A1A12.toInt(), 0xFF1A0500.toInt(), 0xFF000000.toInt()),
    // Ref: negro/rojo-naranja, iconos multicolor, EQ naranja.
    theme("Retro Synthwave", 2, ThemeMode.DARK, 0xFFFF1744.toInt(), 0xFFFF9100.toInt(), 0xFFFF6D00.toInt(), 0xFF0A0505.toInt(), 0xFF160A0A.toInt(), 0xFF201010.toInt(), 0xFFFFF3E0.toInt(), 0xFF5E2727.toInt(), 0xFF3E0A0A.toInt(), 0xFF160505.toInt()),
    theme("Cinematic Music", 0, ThemeMode.DARK, 0xFFE8DCC8.toInt(), 0xFFC9A86A.toInt(), 0xFF9C6644.toInt(), 0xFF171310.toInt(), 0xFF221C17.toInt(), 0xFF2E2620.toInt(), 0xFFF3EAD9.toInt(), 0xFF6B5B49.toInt(), 0xFF2E2620.toInt(), 0xFF171310.toInt()),
    // Ref: Themes con fondo degradado azul verdoso estrellado.
    theme("Ocean Deep", 2, ThemeMode.DARK, 0xFF40C4FF.toInt(), 0xFF0277BD.toInt(), 0xFFFFC400.toInt(), 0xFF04222E.toInt(), 0xFF07303F.toInt(), 0xFF0B3D4F.toInt(), 0xFFE1F5FE.toInt(), 0xFF166B85.toInt(), 0xFF075A73.toInt(), 0xFF03202B.toInt(), alpha = 0.9f),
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
