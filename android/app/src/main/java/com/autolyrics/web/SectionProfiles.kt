@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.autolyrics.web

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Etapa 7 (evolución 2) — Perfiles y respaldos por sección.
 *
 * Cada sección guarda SOLO su parte de Prefs (los 107 campos actuales
 * quedan repartidos sin solapes entre las 7 secciones; ver
 * [SectionProfileCodec.fieldNames]), así se puede respaldar, compartir o
 * restaurar, por ejemplo, solo el audio sin tocar el tema ni las letras.
 * Complementa al perfil JSON global de Data.kt (`toProfileJson`, que no
 * incluye audio ni carpetas): este sí incluye audio, gestos y biblioteca.
 *
 * Campos previstos que TODAVÍA no existen en Prefs (Etapas 4 y 6):
 * `playerDesignId` y los `visualizer*` de estilo/parámetros. No se
 * referencian como campos de Prefs (el archivo compila contra el Prefs
 * actual); viajan dentro del JSON de su sección bajo `_extras` y salen
 * por [SectionExtras] al aplicar. Integración cuando existan en Prefs:
 * 1. Al guardar: `store.create(nombre, seccion, prefs, extras)` con
 *    `SectionExtras(playerDesignId = prefs.playerDesignId, ...)` o
 *    `visualizerStyle = prefs.visualizerStyle, ...` según la sección.
 * 2. Al aplicar: en `onApplyExtras` copiar los extras a Prefs, p. ej.
 *    `updatePrefs(prefs.copy(playerDesignId = extras.playerDesignId
 *    ?: prefs.playerDesignId))` y lo mismo con `visualizer*`
 *    (mapeo 1:1 con VisualizerConfig de Visualizers.kt y con
 *    `PlayerDesign.id` de PlayerDesigns.kt; el nombre también viaja en
 *    `playerDesignName` por si el id cambiara algún día).
 * 3. Si se prefiere, mover los extras a campos reales de Prefs y a
 *    [SectionProfileCodec.captureValues]/`applyValues`; los perfiles ya
 *    guardados seguirían leyéndose porque `_extras` se conserva al
 *    importar/exportar aunque esta versión no lo aplique a Prefs.
 *
 * Persistencia: SharedPreferences propio ("section_profiles_v1"), una
 * sola clave con el array JSON de perfiles (mismo criterio que
 * AdvancedEqPresetStore). No toca `autolyrics_prefs` ni los perfiles de
 * audio por salida; aplicar un perfil sale por el callback `onApply`
 * para que el padre persista con su `updatePrefs` de siempre.
 *
 * Límites honestos:
 * - `customBackgroundPath` e `importedFontPath` viajan como ruta: en
 *   otro teléfono (o tras borrar datos) esa ruta no existirá y el fondo/
 *   fuente no se verán, igual que hoy con el perfil global.
 * - La sección Biblioteca guarda carpetas excluidas/incluidas por
 *   nombre de ruta relativa: en otro teléfono pueden no coincidir.
 * - Aplicar la sección Audio no cambia el perfil por salida activo
 *   (AudioProfiles.kt): al conectar otra salida, su perfil guardado
 *   puede pisar este ajuste, como ya pasa con cualquier cambio manual.
 * - Importar acepta perfiles parciales (solo pisa campos presentes) y
 *   conserva claves desconocidas para compatibilidad futura, con topes
 *   de tamaño/cantidad para no inflar SharedPreferences.
 */

/** Secciones respaldables. El orden es el de la UI. */
enum class ProfileSection(val labelEs: String, val descriptionEs: String) {
    THEME(
        "Tema",
        "Identidad, colores, degradado, fondos, tipografía y animaciones.",
    ),
    PLAYER_DESIGN(
        "Diseño del reproductor",
        "Diseño elegido, portada, controles, progreso y fondo del reproductor.",
    ),
    LYRICS(
        "Letras",
        "Modo, tamaños, colores, alineación y sincronía de las letras.",
    ),
    AUDIO(
        "Audio",
        "EQ, efectos, DSP propio, crossfade, ReplayGain, velocidad y reanudación.",
    ),
    VISUALIZER(
        "Visualizador",
        "Activado y estilo/parámetros del visualizador.",
    ),
    GESTURES(
        "Gestos",
        "Deslizar, doble toque, pellizco y toques en reproductor y letras.",
    ),
    LIBRARY(
        "Biblioteca",
        "Carpetas usadas/apartadas, vista, orden, tarjetas y pestañas.",
    ),
}

/**
 * Valores previstos de Etapas 4/6 que aún no son campos de Prefs.
 * Todo nullable: null = «este perfil no dice nada de esto, no tocar».
 * Los rangos son los de VisualizerConfig (Visualizers.kt) y los ids
 * de `PlayerDesign` (PlayerDesigns.kt: 0 Glassmorphism … 10
 * Cinematográfico); `visualizerStyle` es el ordinal de
 * `VisualizerStyle` (0 Espectro FFT, 1 Barras, 2 Onda, 3 Circular,
 * 4 VU, 5 Osciloscopio, 6 Partículas, 7 Minimalista, 8 Retro).
 */
data class SectionExtras(
    val playerDesignId: Int? = null,
    val playerDesignName: String? = null,
    val visualizerStyle: Int? = null,
    val visualizerSensitivity: Float? = null,
    val visualizerBarCount: Int? = null,
    val visualizerHeightDp: Int? = null,
    val visualizerSizeScale: Float? = null,
    val visualizerAlpha: Float? = null,
    val visualizerIntensity: Float? = null,
    val visualizerFallSpeed: Float? = null,
    val visualizerSmoothing: Float? = null,
    val visualizerAccentArgb: Int? = null,
    val visualizerSecondaryArgb: Int? = null,
    val visualizerShowPeakCaps: Boolean? = null,
) {
    fun isEmpty(): Boolean = this == SectionExtras()

    /** Solo los extras que pertenecen a [section]. */
    fun relevantTo(section: ProfileSection): SectionExtras = when (section) {
        ProfileSection.PLAYER_DESIGN -> SectionExtras(
            playerDesignId = playerDesignId,
            playerDesignName = playerDesignName,
        )
        ProfileSection.VISUALIZER -> copy(
            playerDesignId = null,
            playerDesignName = null,
        )
        else -> SectionExtras()
    }

    fun sanitized(): SectionExtras = copy(
        playerDesignId = playerDesignId?.coerceIn(0, 10),
        playerDesignName = playerDesignName?.trim()?.ifEmpty { null },
        visualizerStyle = visualizerStyle?.coerceIn(0, 8),
        visualizerSensitivity = visualizerSensitivity?.coerceIn(0.2f, 3f),
        visualizerBarCount = visualizerBarCount?.coerceIn(4, 64),
        visualizerHeightDp = visualizerHeightDp?.coerceIn(24, 480),
        visualizerSizeScale = visualizerSizeScale?.coerceIn(0.4f, 2.5f),
        visualizerAlpha = visualizerAlpha?.coerceIn(0f, 1f),
        visualizerIntensity = visualizerIntensity?.coerceIn(0f, 2f),
        visualizerFallSpeed = visualizerFallSpeed?.coerceIn(0f, 1f),
        visualizerSmoothing = visualizerSmoothing?.coerceIn(0f, 1f),
    )

    fun toJson(): JSONObject = JSONObject().apply {
        playerDesignId?.let { put("playerDesignId", it) }
        playerDesignName?.let { put("playerDesignName", it) }
        visualizerStyle?.let { put("visualizerStyle", it) }
        visualizerSensitivity?.let { put("visualizerSensitivity", it.toDouble()) }
        visualizerBarCount?.let { put("visualizerBarCount", it) }
        visualizerHeightDp?.let { put("visualizerHeightDp", it) }
        visualizerSizeScale?.let { put("visualizerSizeScale", it.toDouble()) }
        visualizerAlpha?.let { put("visualizerAlpha", it.toDouble()) }
        visualizerIntensity?.let { put("visualizerIntensity", it.toDouble()) }
        visualizerFallSpeed?.let { put("visualizerFallSpeed", it.toDouble()) }
        visualizerSmoothing?.let { put("visualizerSmoothing", it.toDouble()) }
        visualizerAccentArgb?.let { put("visualizerAccentArgb", it) }
        visualizerSecondaryArgb?.let { put("visualizerSecondaryArgb", it) }
        visualizerShowPeakCaps?.let { put("visualizerShowPeakCaps", it) }
    }

    companion object {
        /** Defaults previstos: Glassmorphism (Identidad C) y Barras. */
        val DEFAULTS = SectionExtras(
            playerDesignId = 0,
            playerDesignName = "GLASSMORPHISM",
            visualizerStyle = 1,
            visualizerSensitivity = 1f,
            visualizerBarCount = 24,
            visualizerHeightDp = 96,
            visualizerSizeScale = 1f,
            visualizerAlpha = 1f,
            visualizerIntensity = 1f,
            visualizerFallSpeed = 0.45f,
            visualizerSmoothing = 0.35f,
            visualizerShowPeakCaps = true,
        )

        fun defaultsFor(section: ProfileSection): SectionExtras =
            DEFAULTS.relevantTo(section)

        fun fromJson(o: JSONObject?): SectionExtras {
            if (o == null) return SectionExtras()
            fun intOrNull(key: String): Int? =
                if (o.has(key) && !o.isNull(key)) o.optInt(key) else null
            fun floatOrNull(key: String): Float? =
                if (o.has(key) && !o.isNull(key)) {
                    o.optDouble(key).toFloat()
                } else null
            return SectionExtras(
                playerDesignId = intOrNull("playerDesignId"),
                playerDesignName = o.optString("playerDesignName")
                    .trim().ifEmpty { null },
                visualizerStyle = intOrNull("visualizerStyle"),
                visualizerSensitivity = floatOrNull("visualizerSensitivity"),
                visualizerBarCount = intOrNull("visualizerBarCount"),
                visualizerHeightDp = intOrNull("visualizerHeightDp"),
                visualizerSizeScale = floatOrNull("visualizerSizeScale"),
                visualizerAlpha = floatOrNull("visualizerAlpha"),
                visualizerIntensity = floatOrNull("visualizerIntensity"),
                visualizerFallSpeed = floatOrNull("visualizerFallSpeed"),
                visualizerSmoothing = floatOrNull("visualizerSmoothing"),
                visualizerAccentArgb = intOrNull("visualizerAccentArgb"),
                visualizerSecondaryArgb = intOrNull("visualizerSecondaryArgb"),
                visualizerShowPeakCaps = if (o.has("visualizerShowPeakCaps")) {
                    o.optBoolean("visualizerShowPeakCaps")
                } else null,
            ).sanitized()
        }
    }
}

/** Resultado de aplicar una sección: prefs nuevas + extras previstos. */
data class SectionApplyResult(
    val prefs: Prefs,
    val extras: SectionExtras,
    val section: ProfileSection,
    val profileName: String?,
)

/** Un perfil guardado de una sección. [valuesJson] es el objeto de valores. */
data class SectionProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val section: ProfileSection,
    val valuesJson: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    fun values(): JSONObject = runCatching { JSONObject(valuesJson) }
        .getOrDefault(JSONObject())

    fun extras(): SectionExtras =
        SectionExtras.fromJson(values().optJSONObject(SectionProfileCodec.KEY_EXTRAS))
            .relevantTo(section)

    /** Prefs resultantes de aplicar este perfil sobre [current]. */
    fun applyTo(current: Prefs): SectionApplyResult =
        SectionProfileCodec.applyValues(section, values(), current)
            .copy(profileName = name)

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("section", section.name)
        put("createdAtMs", createdAtMs)
        put("updatedAtMs", updatedAtMs)
        put("values", values())
    }

    companion object {
        fun fromJsonObject(o: JSONObject): SectionProfile? {
            val section = runCatching {
                ProfileSection.valueOf(o.optString("section"))
            }.getOrNull() ?: return null
            val values = o.optJSONObject("values") ?: return null
            val now = System.currentTimeMillis()
            return SectionProfile(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = o.optString("name").trim()
                    .ifEmpty { "Perfil de ${section.labelEs}" },
                section = section,
                valuesJson = values.toString(),
                createdAtMs = o.optLong("createdAtMs", now),
                updatedAtMs = o.optLong("updatedAtMs", now),
            )
        }
    }
}

private fun jsonIntList(o: JSONObject, key: String, fallback: List<Int>): List<Int> {
    val arr = o.optJSONArray(key)
    if (arr != null) return List(arr.length()) { arr.optInt(it) }
    val raw = o.optString(key, "")
    if (raw.isBlank()) return fallback
    return raw.split(",").mapNotNull { it.trim().toIntOrNull() }
}

private fun jsonStringSet(o: JSONObject, key: String, fallback: Set<String>): Set<String> {
    val arr = o.optJSONArray(key) ?: return fallback
    return List(arr.length()) { arr.optString(it) }
        .filter { it.isNotBlank() }.toSet()
}

/** Conversión sección ⇄ JSON. Sin estado; todo el mapeo vive aquí. */
object SectionProfileCodec {
    const val KEY_EXTRAS = "_extras"
    const val FORMAT_VERSION = 1

    /** Campos de Prefs que pertenecen a cada sección (107 en total). */
    fun fieldNames(section: ProfileSection): List<String> = when (section) {
        ProfileSection.THEME -> listOf("themeMode", "dynamicColor", "seedIndex", "customColorEnabled", "customColorArgb", "surfaceAlpha", "identity", "useCustomTheme", "themePrimary", "themeSecondary", "themeAccent", "themeBackground", "themeSurface", "themeCard", "themeButton", "themeText", "themeIcon", "themeBar", "themeBorder", "gradientStart", "gradientEnd", "bgLibraryStyle", "bgLyricsStyle", "bgDarken", "bgBlurDp", "buttonShape", "fontStyle", "cornerStyle", "fontScaleGlobal", "fontWeightGlobal", "letterSpacingEm", "importedFontPath", "animationMode", "animationSpeed", "animationIntensity")
        ProfileSection.PLAYER_DESIGN -> listOf("roundCover", "backgroundStyle", "customBackgroundPath", "controlSize", "playerLayout", "coverShape", "coverScale", "controlSpacing", "showShuffleRepeat", "progressStyle", "playerBlocksJson")
        ProfileSection.LYRICS -> listOf("lyricsFontScale", "lyricsOffsetMs", "lyricsMode", "lyricsCurrentSp", "lyricsPrevSp", "lyricsNextSp", "lyricsWeight", "lyricsLineSpacing", "lyricsAlign", "lyricsMarginDp", "lyricsColorCurrent", "lyricsColorPrev", "lyricsColorNext", "lyricsColorHighlight", "lyricsShadow", "lyricsOutline", "lyricsAutoHideControls")
        ProfileSection.AUDIO -> listOf("eqEnabled", "eqPreset", "eqBandsMb", "bassBoost", "virtualizer", "loudnessMb", "eqParametric", "parametricBands", "dspEnabled", "dspPreampMb", "dspBassMb", "dspTrebleMb", "dspBalance", "dspWidth", "dspCrossfeed", "dspCompressor", "dspLimiter", "dspNormalize", "dspFirEnabled", "dspFirCutoffKhz", "crossfadeSec", "replayGainMode", "fadeMs", "playbackSpeed", "resumeEnabled")
        ProfileSection.VISUALIZER -> listOf("visualizerEnabled", "visualizerStyle", "visualizerSensitivity", "visualizerBarCount", "visualizerHeightDp", "visualizerSizeScale", "visualizerAlpha", "visualizerIntensity", "visualizerFallSpeed", "visualizerSmoothing", "visualizerUseThemeColor", "visualizerColorArgb", "visualizerShowPeakCaps")
        ProfileSection.GESTURES -> listOf("swipeGestures", "doubleTapGesture", "lyricsPinchZoom", "lyricsSwipeSong", "lyricsDoubleTapPause", "lyricsTapControls")
        ProfileSection.LIBRARY -> listOf("shortFolders", "onlySelectedFolders", "excludedFolders", "includedFolders", "libraryGrid", "libraryCoverSize", "libraryColumns", "libraryDensity", "librarySort", "libraryCardStyle", "showTabFolders", "showTabAlbums", "showTabArtists")
    }

    /** Foto de la sección desde [prefs] (+ extras previstos si aplican). */
    fun captureValues(
        section: ProfileSection,
        prefs: Prefs,
        extras: SectionExtras = SectionExtras(),
    ): JSONObject = JSONObject().apply {
        when (section) {
            ProfileSection.THEME -> {
                put("themeMode", prefs.themeMode.name)
                put("dynamicColor", prefs.dynamicColor)
                put("seedIndex", prefs.seedIndex)
                put("customColorEnabled", prefs.customColorEnabled)
                put("customColorArgb", prefs.customColorArgb)
                put("surfaceAlpha", prefs.surfaceAlpha.toDouble())
                put("identity", prefs.identity)
                put("useCustomTheme", prefs.useCustomTheme)
                put("themePrimary", prefs.themePrimary)
                put("themeSecondary", prefs.themeSecondary)
                put("themeAccent", prefs.themeAccent)
                put("themeBackground", prefs.themeBackground)
                put("themeSurface", prefs.themeSurface)
                put("themeCard", prefs.themeCard)
                put("themeButton", prefs.themeButton)
                put("themeText", prefs.themeText)
                put("themeIcon", prefs.themeIcon)
                put("themeBar", prefs.themeBar)
                put("themeBorder", prefs.themeBorder)
                put("gradientStart", prefs.gradientStart)
                put("gradientEnd", prefs.gradientEnd)
                put("bgLibraryStyle", prefs.bgLibraryStyle)
                put("bgLyricsStyle", prefs.bgLyricsStyle)
                put("bgDarken", prefs.bgDarken.toDouble())
                put("bgBlurDp", prefs.bgBlurDp)
                put("buttonShape", prefs.buttonShape)
                put("fontStyle", prefs.fontStyle)
                put("cornerStyle", prefs.cornerStyle)
                put("fontScaleGlobal", prefs.fontScaleGlobal.toDouble())
                put("fontWeightGlobal", prefs.fontWeightGlobal)
                put("letterSpacingEm", prefs.letterSpacingEm.toDouble())
                put("importedFontPath", prefs.importedFontPath)
                put("animationMode", prefs.animationMode)
                put("animationSpeed", prefs.animationSpeed.toDouble())
                put("animationIntensity", prefs.animationIntensity.toDouble())
            }
            ProfileSection.PLAYER_DESIGN -> {
                put("roundCover", prefs.roundCover)
                put("backgroundStyle", prefs.backgroundStyle)
                put("customBackgroundPath", prefs.customBackgroundPath)
                put("controlSize", prefs.controlSize)
                put("playerLayout", prefs.playerLayout)
                put("coverShape", prefs.coverShape)
                put("coverScale", prefs.coverScale.toDouble())
                put("controlSpacing", prefs.controlSpacing)
                put("showShuffleRepeat", prefs.showShuffleRepeat)
                put("progressStyle", prefs.progressStyle)
                put("playerBlocksJson", prefs.playerBlocksJson)
            }
            ProfileSection.LYRICS -> {
                put("lyricsFontScale", prefs.lyricsFontScale.toDouble())
                put("lyricsOffsetMs", prefs.lyricsOffsetMs)
                put("lyricsMode", prefs.lyricsMode)
                put("lyricsCurrentSp", prefs.lyricsCurrentSp.toDouble())
                put("lyricsPrevSp", prefs.lyricsPrevSp.toDouble())
                put("lyricsNextSp", prefs.lyricsNextSp.toDouble())
                put("lyricsWeight", prefs.lyricsWeight)
                put("lyricsLineSpacing", prefs.lyricsLineSpacing.toDouble())
                put("lyricsAlign", prefs.lyricsAlign)
                put("lyricsMarginDp", prefs.lyricsMarginDp)
                put("lyricsColorCurrent", prefs.lyricsColorCurrent)
                put("lyricsColorPrev", prefs.lyricsColorPrev)
                put("lyricsColorNext", prefs.lyricsColorNext)
                put("lyricsColorHighlight", prefs.lyricsColorHighlight)
                put("lyricsShadow", prefs.lyricsShadow)
                put("lyricsOutline", prefs.lyricsOutline)
                put("lyricsAutoHideControls", prefs.lyricsAutoHideControls)
            }
            ProfileSection.AUDIO -> {
                put("eqEnabled", prefs.eqEnabled)
                put("eqPreset", prefs.eqPreset)
                put("eqBandsMb", JSONArray(prefs.eqBandsMb))
                put("bassBoost", prefs.bassBoost)
                put("virtualizer", prefs.virtualizer)
                put("loudnessMb", prefs.loudnessMb)
                put("eqParametric", prefs.eqParametric)
                put("parametricBands", prefs.parametricBands)
                put("dspEnabled", prefs.dspEnabled)
                put("dspPreampMb", prefs.dspPreampMb)
                put("dspBassMb", prefs.dspBassMb)
                put("dspTrebleMb", prefs.dspTrebleMb)
                put("dspBalance", prefs.dspBalance)
                put("dspWidth", prefs.dspWidth)
                put("dspCrossfeed", prefs.dspCrossfeed)
                put("dspCompressor", prefs.dspCompressor)
                put("dspLimiter", prefs.dspLimiter)
                put("dspNormalize", prefs.dspNormalize)
                put("dspFirEnabled", prefs.dspFirEnabled)
                put("dspFirCutoffKhz", prefs.dspFirCutoffKhz)
                put("crossfadeSec", prefs.crossfadeSec)
                put("replayGainMode", prefs.replayGainMode)
                put("fadeMs", prefs.fadeMs)
                put("playbackSpeed", prefs.playbackSpeed.toDouble())
                put("resumeEnabled", prefs.resumeEnabled)
            }
            ProfileSection.VISUALIZER -> {
                put("visualizerEnabled", prefs.visualizerEnabled)
                put("visualizerStyle", prefs.visualizerStyle)
                put("visualizerSensitivity", prefs.visualizerSensitivity.toDouble())
                put("visualizerBarCount", prefs.visualizerBarCount)
                put("visualizerHeightDp", prefs.visualizerHeightDp)
                put("visualizerSizeScale", prefs.visualizerSizeScale.toDouble())
                put("visualizerAlpha", prefs.visualizerAlpha.toDouble())
                put("visualizerIntensity", prefs.visualizerIntensity.toDouble())
                put("visualizerFallSpeed", prefs.visualizerFallSpeed.toDouble())
                put("visualizerSmoothing", prefs.visualizerSmoothing.toDouble())
                put("visualizerUseThemeColor", prefs.visualizerUseThemeColor)
                put("visualizerColorArgb", prefs.visualizerColorArgb)
                put("visualizerShowPeakCaps", prefs.visualizerShowPeakCaps)
            }
            ProfileSection.GESTURES -> {
                put("swipeGestures", prefs.swipeGestures)
                put("doubleTapGesture", prefs.doubleTapGesture)
                put("lyricsPinchZoom", prefs.lyricsPinchZoom)
                put("lyricsSwipeSong", prefs.lyricsSwipeSong)
                put("lyricsDoubleTapPause", prefs.lyricsDoubleTapPause)
                put("lyricsTapControls", prefs.lyricsTapControls)
            }
            ProfileSection.LIBRARY -> {
                put("shortFolders", prefs.shortFolders)
                put("onlySelectedFolders", prefs.onlySelectedFolders)
                put("excludedFolders", JSONArray(prefs.excludedFolders.sorted()))
                put("includedFolders", JSONArray(prefs.includedFolders.sorted()))
                put("libraryGrid", prefs.libraryGrid)
                put("libraryCoverSize", prefs.libraryCoverSize)
                put("libraryColumns", prefs.libraryColumns)
                put("libraryDensity", prefs.libraryDensity)
                put("librarySort", prefs.librarySort)
                put("libraryCardStyle", prefs.libraryCardStyle)
                put("showTabFolders", prefs.showTabFolders)
                put("showTabAlbums", prefs.showTabAlbums)
                put("showTabArtists", prefs.showTabArtists)
            }
        }
        val relevant = extras.relevantTo(section).sanitized()
        if (!relevant.isEmpty()) put(KEY_EXTRAS, relevant.toJson())
    }

    /**
     * Aplica los valores de una sección sobre [current]: solo pisa los
     * campos presentes en el JSON (un perfil parcial no toca lo demás)
     * y recorta cada valor al rango que usa la app.
     */
    fun applyValues(
        section: ProfileSection,
        values: JSONObject,
        current: Prefs,
    ): SectionApplyResult {
        val o = values
        val next = when (section) {
            ProfileSection.THEME -> current.copy(
                themeMode = if (o.has("themeMode")) runCatching { ThemeMode.valueOf(o.optString("themeMode")) }.getOrDefault(current.themeMode) else current.themeMode,
                dynamicColor = if (o.has("dynamicColor")) o.optBoolean("dynamicColor", current.dynamicColor) else current.dynamicColor,
                seedIndex = if (o.has("seedIndex")) o.optInt("seedIndex", current.seedIndex).coerceIn(0, 6) else current.seedIndex,
                customColorEnabled = if (o.has("customColorEnabled")) o.optBoolean("customColorEnabled", current.customColorEnabled) else current.customColorEnabled,
                customColorArgb = if (o.has("customColorArgb")) o.optInt("customColorArgb", current.customColorArgb) else current.customColorArgb,
                surfaceAlpha = if (o.has("surfaceAlpha")) o.optDouble("surfaceAlpha", current.surfaceAlpha.toDouble()).toFloat().coerceIn(0.4f, 1f) else current.surfaceAlpha,
                identity = if (o.has("identity")) o.optInt("identity", current.identity).coerceIn(0, 2) else current.identity,
                useCustomTheme = if (o.has("useCustomTheme")) o.optBoolean("useCustomTheme", current.useCustomTheme) else current.useCustomTheme,
                themePrimary = if (o.has("themePrimary")) o.optInt("themePrimary", current.themePrimary) else current.themePrimary,
                themeSecondary = if (o.has("themeSecondary")) o.optInt("themeSecondary", current.themeSecondary) else current.themeSecondary,
                themeAccent = if (o.has("themeAccent")) o.optInt("themeAccent", current.themeAccent) else current.themeAccent,
                themeBackground = if (o.has("themeBackground")) o.optInt("themeBackground", current.themeBackground) else current.themeBackground,
                themeSurface = if (o.has("themeSurface")) o.optInt("themeSurface", current.themeSurface) else current.themeSurface,
                themeCard = if (o.has("themeCard")) o.optInt("themeCard", current.themeCard) else current.themeCard,
                themeButton = if (o.has("themeButton")) o.optInt("themeButton", current.themeButton) else current.themeButton,
                themeText = if (o.has("themeText")) o.optInt("themeText", current.themeText) else current.themeText,
                themeIcon = if (o.has("themeIcon")) o.optInt("themeIcon", current.themeIcon) else current.themeIcon,
                themeBar = if (o.has("themeBar")) o.optInt("themeBar", current.themeBar) else current.themeBar,
                themeBorder = if (o.has("themeBorder")) o.optInt("themeBorder", current.themeBorder) else current.themeBorder,
                gradientStart = if (o.has("gradientStart")) o.optInt("gradientStart", current.gradientStart) else current.gradientStart,
                gradientEnd = if (o.has("gradientEnd")) o.optInt("gradientEnd", current.gradientEnd) else current.gradientEnd,
                bgLibraryStyle = if (o.has("bgLibraryStyle")) o.optInt("bgLibraryStyle", current.bgLibraryStyle).coerceIn(0, 3) else current.bgLibraryStyle,
                bgLyricsStyle = if (o.has("bgLyricsStyle")) o.optInt("bgLyricsStyle", current.bgLyricsStyle).coerceIn(0, 3) else current.bgLyricsStyle,
                bgDarken = if (o.has("bgDarken")) o.optDouble("bgDarken", current.bgDarken.toDouble()).toFloat().coerceIn(0f, 0.9f) else current.bgDarken,
                bgBlurDp = if (o.has("bgBlurDp")) o.optInt("bgBlurDp", current.bgBlurDp).coerceIn(0, 80) else current.bgBlurDp,
                buttonShape = if (o.has("buttonShape")) o.optInt("buttonShape", current.buttonShape).coerceIn(0, 2) else current.buttonShape,
                fontStyle = if (o.has("fontStyle")) o.optInt("fontStyle", current.fontStyle).coerceIn(0, 3) else current.fontStyle,
                cornerStyle = if (o.has("cornerStyle")) o.optInt("cornerStyle", current.cornerStyle).coerceIn(0, 2) else current.cornerStyle,
                fontScaleGlobal = if (o.has("fontScaleGlobal")) o.optDouble("fontScaleGlobal", current.fontScaleGlobal.toDouble()).toFloat().coerceIn(0.8f, 1.4f) else current.fontScaleGlobal,
                fontWeightGlobal = if (o.has("fontWeightGlobal")) o.optInt("fontWeightGlobal", current.fontWeightGlobal).coerceIn(300, 800) else current.fontWeightGlobal,
                letterSpacingEm = if (o.has("letterSpacingEm")) o.optDouble("letterSpacingEm", current.letterSpacingEm.toDouble()).toFloat().coerceIn(-0.02f, 0.12f) else current.letterSpacingEm,
                importedFontPath = if (o.has("importedFontPath")) o.optString("importedFontPath", current.importedFontPath) else current.importedFontPath,
                animationMode = if (o.has("animationMode")) o.optInt("animationMode", current.animationMode).coerceIn(0, 2) else current.animationMode,
                animationSpeed = if (o.has("animationSpeed")) o.optDouble("animationSpeed", current.animationSpeed.toDouble()).toFloat().coerceIn(0.25f, 2.5f) else current.animationSpeed,
                animationIntensity = if (o.has("animationIntensity")) o.optDouble("animationIntensity", current.animationIntensity.toDouble()).toFloat().coerceIn(0f, 1.5f) else current.animationIntensity,
            )
            ProfileSection.PLAYER_DESIGN -> current.copy(
                roundCover = if (o.has("roundCover")) o.optBoolean("roundCover", current.roundCover) else current.roundCover,
                backgroundStyle = if (o.has("backgroundStyle")) o.optInt("backgroundStyle", current.backgroundStyle).coerceIn(0, 4) else current.backgroundStyle,
                customBackgroundPath = if (o.has("customBackgroundPath")) o.optString("customBackgroundPath", current.customBackgroundPath) else current.customBackgroundPath,
                controlSize = if (o.has("controlSize")) o.optInt("controlSize", current.controlSize).coerceIn(0, 2) else current.controlSize,
                playerLayout = if (o.has("playerLayout")) o.optInt("playerLayout", current.playerLayout).coerceIn(0, 2) else current.playerLayout,
                coverShape = if (o.has("coverShape")) o.optInt("coverShape", current.coverShape).coerceIn(0, 3) else current.coverShape,
                coverScale = if (o.has("coverScale")) o.optDouble("coverScale", current.coverScale.toDouble()).toFloat().coerceIn(0.6f, 1f) else current.coverScale,
                controlSpacing = if (o.has("controlSpacing")) o.optInt("controlSpacing", current.controlSpacing).coerceIn(0, 32) else current.controlSpacing,
                showShuffleRepeat = if (o.has("showShuffleRepeat")) o.optBoolean("showShuffleRepeat", current.showShuffleRepeat) else current.showShuffleRepeat,
                progressStyle = if (o.has("progressStyle")) o.optInt("progressStyle", current.progressStyle).coerceIn(0, 2) else current.progressStyle,
                playerBlocksJson = if (o.has("playerBlocksJson")) {
                    canonicalPlayerBlocksJson(o.optString("playerBlocksJson", current.playerBlocksJson))
                        ?: current.playerBlocksJson
                } else current.playerBlocksJson,
            )
            ProfileSection.LYRICS -> current.copy(
                lyricsFontScale = if (o.has("lyricsFontScale")) o.optDouble("lyricsFontScale", current.lyricsFontScale.toDouble()).toFloat().coerceIn(0.5f, 2.2f) else current.lyricsFontScale,
                lyricsOffsetMs = if (o.has("lyricsOffsetMs")) o.optInt("lyricsOffsetMs", current.lyricsOffsetMs).coerceIn(-5000, 5000) else current.lyricsOffsetMs,
                lyricsMode = if (o.has("lyricsMode")) o.optInt("lyricsMode", current.lyricsMode).coerceIn(0, 6) else current.lyricsMode,
                lyricsCurrentSp = if (o.has("lyricsCurrentSp")) o.optDouble("lyricsCurrentSp", current.lyricsCurrentSp.toDouble()).toFloat().coerceIn(16f, 72f) else current.lyricsCurrentSp,
                lyricsPrevSp = if (o.has("lyricsPrevSp")) o.optDouble("lyricsPrevSp", current.lyricsPrevSp.toDouble()).toFloat().coerceIn(12f, 48f) else current.lyricsPrevSp,
                lyricsNextSp = if (o.has("lyricsNextSp")) o.optDouble("lyricsNextSp", current.lyricsNextSp.toDouble()).toFloat().coerceIn(12f, 48f) else current.lyricsNextSp,
                lyricsWeight = if (o.has("lyricsWeight")) o.optInt("lyricsWeight", current.lyricsWeight).coerceIn(400, 900) else current.lyricsWeight,
                lyricsLineSpacing = if (o.has("lyricsLineSpacing")) o.optDouble("lyricsLineSpacing", current.lyricsLineSpacing.toDouble()).toFloat().coerceIn(0.9f, 1.8f) else current.lyricsLineSpacing,
                lyricsAlign = if (o.has("lyricsAlign")) o.optInt("lyricsAlign", current.lyricsAlign).coerceIn(0, 2) else current.lyricsAlign,
                lyricsMarginDp = if (o.has("lyricsMarginDp")) o.optInt("lyricsMarginDp", current.lyricsMarginDp).coerceIn(0, 64) else current.lyricsMarginDp,
                lyricsColorCurrent = if (o.has("lyricsColorCurrent")) o.optInt("lyricsColorCurrent", current.lyricsColorCurrent) else current.lyricsColorCurrent,
                lyricsColorPrev = if (o.has("lyricsColorPrev")) o.optInt("lyricsColorPrev", current.lyricsColorPrev) else current.lyricsColorPrev,
                lyricsColorNext = if (o.has("lyricsColorNext")) o.optInt("lyricsColorNext", current.lyricsColorNext) else current.lyricsColorNext,
                lyricsColorHighlight = if (o.has("lyricsColorHighlight")) o.optInt("lyricsColorHighlight", current.lyricsColorHighlight) else current.lyricsColorHighlight,
                lyricsShadow = if (o.has("lyricsShadow")) o.optBoolean("lyricsShadow", current.lyricsShadow) else current.lyricsShadow,
                lyricsOutline = if (o.has("lyricsOutline")) o.optBoolean("lyricsOutline", current.lyricsOutline) else current.lyricsOutline,
                lyricsAutoHideControls = if (o.has("lyricsAutoHideControls")) o.optBoolean("lyricsAutoHideControls", current.lyricsAutoHideControls) else current.lyricsAutoHideControls,
            )
            ProfileSection.AUDIO -> current.copy(
                eqEnabled = if (o.has("eqEnabled")) o.optBoolean("eqEnabled", current.eqEnabled) else current.eqEnabled,
                eqPreset = if (o.has("eqPreset")) o.optString("eqPreset", current.eqPreset) else current.eqPreset,
                eqBandsMb = if (o.has("eqBandsMb")) jsonIntList(o, "eqBandsMb", current.eqBandsMb) else current.eqBandsMb,
                bassBoost = if (o.has("bassBoost")) o.optInt("bassBoost", current.bassBoost).coerceIn(0, 1000) else current.bassBoost,
                virtualizer = if (o.has("virtualizer")) o.optInt("virtualizer", current.virtualizer).coerceIn(0, 1000) else current.virtualizer,
                loudnessMb = if (o.has("loudnessMb")) o.optInt("loudnessMb", current.loudnessMb).coerceIn(-1000, 1500) else current.loudnessMb,
                eqParametric = if (o.has("eqParametric")) o.optBoolean("eqParametric", current.eqParametric) else current.eqParametric,
                parametricBands = if (o.has("parametricBands")) o.optString("parametricBands", current.parametricBands) else current.parametricBands,
                dspEnabled = if (o.has("dspEnabled")) o.optBoolean("dspEnabled", current.dspEnabled) else current.dspEnabled,
                dspPreampMb = if (o.has("dspPreampMb")) o.optInt("dspPreampMb", current.dspPreampMb).coerceIn(-1500, 1500) else current.dspPreampMb,
                dspBassMb = if (o.has("dspBassMb")) o.optInt("dspBassMb", current.dspBassMb).coerceIn(-1200, 1200) else current.dspBassMb,
                dspTrebleMb = if (o.has("dspTrebleMb")) o.optInt("dspTrebleMb", current.dspTrebleMb).coerceIn(-1200, 1200) else current.dspTrebleMb,
                dspBalance = if (o.has("dspBalance")) o.optInt("dspBalance", current.dspBalance).coerceIn(-100, 100) else current.dspBalance,
                dspWidth = if (o.has("dspWidth")) o.optInt("dspWidth", current.dspWidth).coerceIn(0, 200) else current.dspWidth,
                dspCrossfeed = if (o.has("dspCrossfeed")) o.optInt("dspCrossfeed", current.dspCrossfeed).coerceIn(0, 100) else current.dspCrossfeed,
                dspCompressor = if (o.has("dspCompressor")) o.optInt("dspCompressor", current.dspCompressor).coerceIn(0, 100) else current.dspCompressor,
                dspLimiter = if (o.has("dspLimiter")) o.optBoolean("dspLimiter", current.dspLimiter) else current.dspLimiter,
                dspNormalize = if (o.has("dspNormalize")) o.optBoolean("dspNormalize", current.dspNormalize) else current.dspNormalize,
                dspFirEnabled = if (o.has("dspFirEnabled")) o.optBoolean("dspFirEnabled", current.dspFirEnabled) else current.dspFirEnabled,
                dspFirCutoffKhz = if (o.has("dspFirCutoffKhz")) o.optInt("dspFirCutoffKhz", current.dspFirCutoffKhz).coerceIn(8, 20) else current.dspFirCutoffKhz,
                crossfadeSec = if (o.has("crossfadeSec")) o.optInt("crossfadeSec", current.crossfadeSec).coerceIn(0, 12) else current.crossfadeSec,
                replayGainMode = if (o.has("replayGainMode")) o.optInt("replayGainMode", current.replayGainMode).coerceIn(0, 2) else current.replayGainMode,
                fadeMs = if (o.has("fadeMs")) o.optInt("fadeMs", current.fadeMs).coerceIn(0, 2000) else current.fadeMs,
                playbackSpeed = if (o.has("playbackSpeed")) o.optDouble("playbackSpeed", current.playbackSpeed.toDouble()).toFloat().coerceIn(0.5f, 2f) else current.playbackSpeed,
                resumeEnabled = if (o.has("resumeEnabled")) o.optBoolean("resumeEnabled", current.resumeEnabled) else current.resumeEnabled,
            )
            ProfileSection.VISUALIZER -> current.copy(
                visualizerEnabled = o.optBoolean("visualizerEnabled", current.visualizerEnabled),
                visualizerStyle = o.optInt("visualizerStyle", current.visualizerStyle).coerceIn(0, 8),
                visualizerSensitivity = o.optDouble("visualizerSensitivity", current.visualizerSensitivity.toDouble()).toFloat().coerceIn(0.2f, 3f),
                visualizerBarCount = o.optInt("visualizerBarCount", current.visualizerBarCount).coerceIn(4, 64),
                visualizerHeightDp = o.optInt("visualizerHeightDp", current.visualizerHeightDp).coerceIn(24, 240),
                visualizerSizeScale = o.optDouble("visualizerSizeScale", current.visualizerSizeScale.toDouble()).toFloat().coerceIn(0.4f, 2.5f),
                visualizerAlpha = o.optDouble("visualizerAlpha", current.visualizerAlpha.toDouble()).toFloat().coerceIn(0f, 1f),
                visualizerIntensity = o.optDouble("visualizerIntensity", current.visualizerIntensity.toDouble()).toFloat().coerceIn(0f, 2f),
                visualizerFallSpeed = o.optDouble("visualizerFallSpeed", current.visualizerFallSpeed.toDouble()).toFloat().coerceIn(0f, 1f),
                visualizerSmoothing = o.optDouble("visualizerSmoothing", current.visualizerSmoothing.toDouble()).toFloat().coerceIn(0f, 1f),
                visualizerUseThemeColor = o.optBoolean("visualizerUseThemeColor", current.visualizerUseThemeColor),
                visualizerColorArgb = o.optInt("visualizerColorArgb", current.visualizerColorArgb),
                visualizerShowPeakCaps = o.optBoolean("visualizerShowPeakCaps", current.visualizerShowPeakCaps),
            )
            ProfileSection.GESTURES -> current.copy(
                swipeGestures = if (o.has("swipeGestures")) o.optBoolean("swipeGestures", current.swipeGestures) else current.swipeGestures,
                doubleTapGesture = if (o.has("doubleTapGesture")) o.optBoolean("doubleTapGesture", current.doubleTapGesture) else current.doubleTapGesture,
                lyricsPinchZoom = if (o.has("lyricsPinchZoom")) o.optBoolean("lyricsPinchZoom", current.lyricsPinchZoom) else current.lyricsPinchZoom,
                lyricsSwipeSong = if (o.has("lyricsSwipeSong")) o.optBoolean("lyricsSwipeSong", current.lyricsSwipeSong) else current.lyricsSwipeSong,
                lyricsDoubleTapPause = if (o.has("lyricsDoubleTapPause")) o.optBoolean("lyricsDoubleTapPause", current.lyricsDoubleTapPause) else current.lyricsDoubleTapPause,
                lyricsTapControls = if (o.has("lyricsTapControls")) o.optBoolean("lyricsTapControls", current.lyricsTapControls) else current.lyricsTapControls,
            )
            ProfileSection.LIBRARY -> current.copy(
                shortFolders = if (o.has("shortFolders")) o.optBoolean("shortFolders", current.shortFolders) else current.shortFolders,
                onlySelectedFolders = if (o.has("onlySelectedFolders")) o.optBoolean("onlySelectedFolders", current.onlySelectedFolders) else current.onlySelectedFolders,
                excludedFolders = if (o.has("excludedFolders")) jsonStringSet(o, "excludedFolders", current.excludedFolders) else current.excludedFolders,
                includedFolders = if (o.has("includedFolders")) jsonStringSet(o, "includedFolders", current.includedFolders) else current.includedFolders,
                libraryGrid = if (o.has("libraryGrid")) o.optBoolean("libraryGrid", current.libraryGrid) else current.libraryGrid,
                libraryCoverSize = if (o.has("libraryCoverSize")) o.optInt("libraryCoverSize", current.libraryCoverSize).coerceIn(0, 2) else current.libraryCoverSize,
                libraryColumns = if (o.has("libraryColumns")) o.optInt("libraryColumns", current.libraryColumns).coerceIn(0, 4) else current.libraryColumns,
                libraryDensity = if (o.has("libraryDensity")) o.optInt("libraryDensity", current.libraryDensity).coerceIn(0, 2) else current.libraryDensity,
                librarySort = if (o.has("librarySort")) o.optInt("librarySort", current.librarySort).coerceIn(0, 3) else current.librarySort,
                libraryCardStyle = if (o.has("libraryCardStyle")) o.optInt("libraryCardStyle", current.libraryCardStyle).coerceIn(0, 2) else current.libraryCardStyle,
                showTabFolders = if (o.has("showTabFolders")) o.optBoolean("showTabFolders", current.showTabFolders) else current.showTabFolders,
                showTabAlbums = if (o.has("showTabAlbums")) o.optBoolean("showTabAlbums", current.showTabAlbums) else current.showTabAlbums,
                showTabArtists = if (o.has("showTabArtists")) o.optBoolean("showTabArtists", current.showTabArtists) else current.showTabArtists,
            )
        }
        val extras = SectionExtras.fromJson(o.optJSONObject(KEY_EXTRAS))
            .relevantTo(section).sanitized()
        return SectionApplyResult(next, extras, section, null)
    }
    /** Defaults de fábrica de una sección aplicados sobre [current]. */
    fun defaultsFor(section: ProfileSection, current: Prefs): SectionApplyResult =
        applyValues(
            section,
            captureValues(section, Prefs(), SectionExtras.DEFAULTS),
            current,
        )

    /** Envoltura de exportación de un solo perfil. */
    fun exportProfileJson(profile: SectionProfile): String = JSONObject().apply {
        put("app", "Music-lyrics")
        put("kind", "section-profile")
        put("version", FORMAT_VERSION)
        put("exportedAtMs", System.currentTimeMillis())
        put("profile", profile.toJsonObject())
    }.toString(2)

    /** Envoltura de exportación de varios perfiles (sección o completo). */
    fun exportProfilesJson(profiles: List<SectionProfile>): String =
        JSONObject().apply {
            put("app", "Music-lyrics")
            put("kind", "section-profiles-backup")
            put("version", FORMAT_VERSION)
            put("exportedAtMs", System.currentTimeMillis())
            put("profiles", JSONArray().apply {
                profiles.forEach { put(it.toJsonObject()) }
            })
        }.toString(2)

    /**
     * Lee un JSON exportado (un perfil o un respaldo completo; también
     * acepta el objeto de perfil suelto o un array de perfiles).
     * Devuelve los perfiles válidos; los inválidos se cuentan aparte
     * en el llamador comparando tamaños si hace falta.
     */
    fun parseExportJson(raw: String): List<SectionProfile> {
        val text = raw.trim()
        if (text.isEmpty() || text.length > MAX_IMPORT_CHARS) return emptyList()
        return runCatching {
            val profiles = mutableListOf<SectionProfile>()
            fun addObject(o: JSONObject?) {
                if (o == null || profiles.size >= MAX_IMPORT_PROFILES) return
                SectionProfile.fromJsonObject(o)?.let { profiles += it }
            }
            when {
                text.startsWith("[") -> {
                    val arr = JSONArray(text)
                    for (i in 0 until arr.length()) addObject(arr.optJSONObject(i))
                }
                else -> {
                    val root = JSONObject(text)
                    when {
                        root.has("profiles") -> {
                            val arr = root.optJSONArray("profiles")
                            if (arr != null) {
                                for (i in 0 until arr.length()) {
                                    addObject(arr.optJSONObject(i))
                                }
                            }
                        }
                        root.has("profile") -> addObject(root.optJSONObject("profile"))
                        else -> addObject(root)
                    }
                }
            }
            profiles
        }.getOrDefault(emptyList())
    }

    const val MAX_IMPORT_CHARS = 2_000_000
    const val MAX_IMPORT_PROFILES = 500
}

/** Defaults de [section] sobre estas prefs (sin tocar las demás secciones). */
fun Prefs.withSectionDefaults(section: ProfileSection): Prefs =
    SectionProfileCodec.defaultsFor(section, this).prefs

enum class SectionImportMode {
    /** Añade los importados; si un id ya existe se le da uno nuevo. */
    ADD,

    /** Sustituye TODOS los perfiles guardados por los importados. */
    REPLACE_ALL,
}

data class SectionImportResult(
    val imported: List<SectionProfile>,
    val error: String? = null,
) {
    val ok: Boolean get() = error == null && imported.isNotEmpty()
}

/**
 * Almacén de perfiles por sección en SharedPreferences propio.
 * Todas las operaciones devuelven el resultado ya persistido.
 */
class SectionProfileStore(context: Context) {
    private val sp = context.getSharedPreferences(
        "section_profiles_v1", Context.MODE_PRIVATE,
    )

    @Synchronized
    fun list(section: ProfileSection? = null): List<SectionProfile> {
        val raw = sp.getString(KEY_PROFILES, null) ?: return emptyList()
        val all = runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                arr.optJSONObject(i)?.let { SectionProfile.fromJsonObject(it) }
            }.filterNotNull().distinctBy { it.id }
        }.getOrDefault(emptyList())
        val filtered = if (section == null) all else all.filter { it.section == section }
        return filtered.sortedWith(
            compareBy<SectionProfile> { it.section.ordinal }
                .thenBy { it.name.lowercase(Locale.ROOT) },
        )
    }

    @Synchronized
    fun get(id: String): SectionProfile? = list().firstOrNull { it.id == id }

    @Synchronized
    private fun saveAll(profiles: List<SectionProfile>) {
        val arr = JSONArray()
        profiles.distinctBy { it.id }.forEach { arr.put(it.toJsonObject()) }
        sp.edit().putString(KEY_PROFILES, arr.toString()).apply()
    }

    /** Nombre libre dentro de la sección: agrega « (2)», « (3)»… si choca. */
    @Synchronized
    fun uniqueName(
        section: ProfileSection,
        desired: String,
        excludeId: String? = null,
    ): String {
        val base = desired.trim().ifEmpty { "Mi perfil de ${section.labelEs}" }
        val taken = list(section).filter { it.id != excludeId }
            .map { it.name.lowercase(Locale.ROOT) }.toSet()
        if (base.lowercase(Locale.ROOT) !in taken) return base
        var n = 2
        while ("$base ($n)".lowercase(Locale.ROOT) in taken) n++
        return "$base ($n)"
    }

    /** Crea un perfil con la foto actual de [section] desde [prefs]. */
    @Synchronized
    fun create(
        name: String,
        section: ProfileSection,
        prefs: Prefs,
        extras: SectionExtras = SectionExtras(),
    ): SectionProfile {
        val now = System.currentTimeMillis()
        val profile = SectionProfile(
            name = uniqueName(section, name),
            section = section,
            valuesJson = SectionProfileCodec
                .captureValues(section, prefs, extras).toString(),
            createdAtMs = now,
            updatedAtMs = now,
        )
        saveAll(list() + profile)
        return profile
    }

    /**
     * Respaldo completo del ajuste actual: un perfil por sección (7),
     * con nombres «<prefijo> · <sección>». Devuelve los creados.
     */
    @Synchronized
    fun createCompleteSnapshot(
        namePrefix: String,
        prefs: Prefs,
        extras: SectionExtras = SectionExtras(),
    ): List<SectionProfile> {
        val prefix = namePrefix.trim().ifEmpty { "Respaldo completo" }
        return ProfileSection.entries.map { section ->
            create("$prefix · ${section.labelEs}", section, prefs, extras)
        }
    }

    /** Duplica un perfil (mismo contenido, id nuevo). Null si no existe. */
    @Synchronized
    fun duplicate(id: String, newName: String? = null): SectionProfile? {
        val source = get(id) ?: return null
        val now = System.currentTimeMillis()
        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            name = uniqueName(
                source.section,
                newName ?: "${source.name} copia",
            ),
            createdAtMs = now,
            updatedAtMs = now,
        )
        saveAll(list() + copy)
        return copy
    }

    /** Renombra; null si no existe o el nombre va vacío. */
    @Synchronized
    fun rename(id: String, newName: String): SectionProfile? {
        if (newName.isBlank()) return null
        val current = get(id) ?: return null
        val renamed = current.copy(
            name = uniqueName(current.section, newName, excludeId = id),
            updatedAtMs = System.currentTimeMillis(),
        )
        saveAll(list().map { if (it.id == id) renamed else it })
        return renamed
    }

    /** Sobrescribe el contenido de un perfil con el ajuste actual. */
    @Synchronized
    fun updateSnapshot(
        id: String,
        prefs: Prefs,
        extras: SectionExtras = SectionExtras(),
    ): SectionProfile? {
        val current = get(id) ?: return null
        val updated = current.copy(
            valuesJson = SectionProfileCodec
                .captureValues(current.section, prefs, extras).toString(),
            updatedAtMs = System.currentTimeMillis(),
        )
        saveAll(list().map { if (it.id == id) updated else it })
        return updated
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val all = list()
        if (all.none { it.id == id }) return false
        saveAll(all.filter { it.id != id })
        return true
    }

    /** JSON exportable de un perfil; null si no existe. */
    fun exportProfileJson(id: String): String? =
        get(id)?.let { SectionProfileCodec.exportProfileJson(it) }

    /** JSON con todos los perfiles guardados de una sección. */
    fun exportSectionJson(section: ProfileSection): String =
        SectionProfileCodec.exportProfilesJson(list(section))

    /** JSON con TODOS los perfiles guardados (respaldo completo). */
    fun exportAllJson(): String =
        SectionProfileCodec.exportProfilesJson(list())

    /**
     * JSON completo del ajuste ACTUAL sin guardarlo: un perfil por
     * sección dentro de un solo respaldo importable.
     */
    fun exportCompleteSnapshotJson(
        prefs: Prefs,
        extras: SectionExtras = SectionExtras(),
        namePrefix: String = "Respaldo completo",
    ): String {
        val now = System.currentTimeMillis()
        val prefix = namePrefix.trim().ifEmpty { "Respaldo completo" }
        val profiles = ProfileSection.entries.map { section ->
            SectionProfile(
                name = "$prefix · ${section.labelEs}",
                section = section,
                valuesJson = SectionProfileCodec
                    .captureValues(section, prefs, extras).toString(),
                createdAtMs = now,
                updatedAtMs = now,
            )
        }
        return SectionProfileCodec.exportProfilesJson(profiles)
    }

    /** JSON de una sola sección del ajuste actual, sin guardarlo. */
    fun exportSectionSnapshotJson(
        section: ProfileSection,
        prefs: Prefs,
        extras: SectionExtras = SectionExtras(),
        name: String = "Mi perfil de ${section.labelEs}",
    ): String = SectionProfileCodec.exportProfileJson(
        SectionProfile(
            name = name.trim().ifEmpty { "Mi perfil de ${section.labelEs}" },
            section = section,
            valuesJson = SectionProfileCodec
                .captureValues(section, prefs, extras).toString(),
        ),
    )

    /**
     * Importa un JSON de perfil o respaldo. En modo ADD los ids que ya
     * existan se regeneran y los nombres se hacen únicos por sección;
     * en REPLACE_ALL se sustituye todo lo guardado (solo si el JSON
     * trae al menos un perfil válido).
     */
    @Synchronized
    fun importJson(
        raw: String,
        mode: SectionImportMode = SectionImportMode.ADD,
    ): SectionImportResult {
        if (raw.length > SectionProfileCodec.MAX_IMPORT_CHARS) {
            return SectionImportResult(
                emptyList(),
                "El archivo es demasiado grande para ser un respaldo válido.",
            )
        }
        val parsed = SectionProfileCodec.parseExportJson(raw)
        if (parsed.isEmpty()) {
            return SectionImportResult(
                emptyList(),
                "No se encontró ningún perfil de sección válido en el JSON.",
            )
        }
        val existing = if (mode == SectionImportMode.REPLACE_ALL) {
            emptyList()
        } else list()
        val usedIds = existing.map { it.id }.toMutableSet()
        val imported = parsed.map { profile ->
            val withId = if (profile.id in usedIds) {
                profile.copy(id = UUID.randomUUID().toString())
            } else profile
            usedIds += withId.id
            withId
        }
        // Nombres únicos por sección contra lo ya guardado y entre sí.
        val result = mutableListOf<SectionProfile>()
        val pool = existing.toMutableList()
        for (profile in imported) {
            val taken = pool.filter { it.section == profile.section }
                .map { it.name.lowercase(Locale.ROOT) }.toSet()
            var name = profile.name
            if (name.lowercase(Locale.ROOT) in taken) {
                var n = 2
                while ("$name ($n)".lowercase(Locale.ROOT) in taken) n++
                name = "$name ($n)"
            }
            val finalProfile = profile.copy(name = name)
            result += finalProfile
            pool += finalProfile
        }
        saveAll(existing + result)
        return SectionImportResult(result)
    }

    companion object {
        private const val KEY_PROFILES = "profiles_json"
    }
}

/**
 * Gestor reutilizable de perfiles por sección: crear desde el ajuste
 * actual, aplicar, duplicar, renombrar, actualizar, eliminar,
 * exportar/importar JSON (portapapeles y archivo) por sección y
 * completo, y restaurar los defaults de la sección elegida.
 *
 * No persiste Prefs por su cuenta: aplicar sale por [onApply] (el
 * padre guarda con su `updatePrefs`) y los extras previstos por
 * [onApplyExtras]. Si la sección aplicada es Audio y [applyAudioFx]
 * está activo, también llama a `AudioFx.apply` para que suene al
 * momento aunque el `onApply` del padre solo guarde; si el padre ya
 * lo hace (como el `update` del diálogo EQ), la doble llamada es
 * inocua. Pensado para vivir dentro de un Column con scroll (no usa
 * listas perezosas anidadas).
 */
@Composable
fun SectionProfileManager(
    currentPrefs: Prefs,
    onApply: (Prefs) -> Unit,
    modifier: Modifier = Modifier,
    currentExtras: SectionExtras = SectionExtras(),
    onApplyExtras: (SectionExtras, ProfileSection) -> Unit = { _, _ -> },
    initialSection: ProfileSection = ProfileSection.THEME,
    store: SectionProfileStore? = null,
    applyAudioFx: Boolean = true,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val profileStore = remember(store, context) {
        store ?: SectionProfileStore(context)
    }
    var section by remember { mutableStateOf(initialSection) }
    var profiles by remember(profileStore) {
        mutableStateOf(profileStore.list())
    }
    var message by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<SectionProfile?>(null) }
    var renameName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<SectionProfile?>(null) }
    var restoreConfirm by remember { mutableStateOf(false) }
    var exportTitle by remember { mutableStateOf<String?>(null) }
    var exportText by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importReplace by remember { mutableStateOf(false) }
    val dateFormat = remember {
        SimpleDateFormat("d MMM yyyy HH:mm", Locale("es"))
    }

    fun refresh() {
        profiles = profileStore.list()
    }

    fun applyResult(result: SectionApplyResult, what: String) {
        // V4 P0: ruta ÚNICA de aplicación. Antes onApply(result.prefs) y
        // después onApplyExtras copiaba sobre el `prefs` capturado (viejo),
        // sobrescribiendo la sección recién aplicada. Ahora los extras se
        // fusionan sobre result.prefs y se entrega un solo Prefs.
        val e = result.extras
        val merged = result.prefs.copy(
            playerDesignId = e.playerDesignId ?: result.prefs.playerDesignId,
            visualizerStyle = e.visualizerStyle ?: result.prefs.visualizerStyle,
            visualizerSensitivity = e.visualizerSensitivity ?: result.prefs.visualizerSensitivity,
            visualizerBarCount = e.visualizerBarCount ?: result.prefs.visualizerBarCount,
            visualizerHeightDp = (e.visualizerHeightDp ?: result.prefs.visualizerHeightDp).coerceIn(24, 240),
            visualizerSizeScale = e.visualizerSizeScale ?: result.prefs.visualizerSizeScale,
            visualizerAlpha = e.visualizerAlpha ?: result.prefs.visualizerAlpha,
            visualizerIntensity = e.visualizerIntensity ?: result.prefs.visualizerIntensity,
            visualizerFallSpeed = e.visualizerFallSpeed ?: result.prefs.visualizerFallSpeed,
            visualizerSmoothing = e.visualizerSmoothing ?: result.prefs.visualizerSmoothing,
            visualizerColorArgb = e.visualizerAccentArgb ?: result.prefs.visualizerColorArgb,
            visualizerUseThemeColor = if (e.visualizerAccentArgb != null) false else result.prefs.visualizerUseThemeColor,
            visualizerShowPeakCaps = e.visualizerShowPeakCaps ?: result.prefs.visualizerShowPeakCaps,
        )
        onApply(merged)
        if (applyAudioFx && result.section == ProfileSection.AUDIO) {
            AudioFx.apply(merged)
        }
        message = what
    }

    fun doImport(raw: String) {
        val mode = if (importReplace) {
            SectionImportMode.REPLACE_ALL
        } else SectionImportMode.ADD
        val result = profileStore.importJson(raw, mode)
        if (result.ok) {
            refresh()
            val sections = result.imported.map { it.section.labelEs }
                .distinct().joinToString(", ")
            message = "Importados ${result.imported.size} perfil(es): $sections"
            showImport = false
            importText = ""
        } else {
            message = result.error ?: "JSON no válido"
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            val text = exportText
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(text.toByteArray())
                        } ?: error("sin salida")
                        true
                    }.getOrDefault(false)
                }
                message = if (ok) {
                    "Respaldo guardado en archivo"
                } else "No se pudo guardar el archivo"
            }
        }
    }
    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (text != null) doImport(text)
                else message = "No se pudo leer el archivo"
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Perfiles por sección",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "Guarda y restaura cada parte por separado: tema, diseño, " +
                "letras, audio, visualizador, gestos y biblioteca. " +
                "Aplicar un perfil solo cambia su sección.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProfileSection.entries.forEach { candidate ->
                FilterChip(
                    selected = section == candidate,
                    onClick = { section = candidate },
                    label = { Text(candidate.labelEs) },
                )
            }
        }
        Text(
            section.descriptionEs,
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = {
                createName = ""
                showCreate = true
            }) { Text("Guardar ${section.labelEs} actual") }
            TextButton(onClick = { restoreConfirm = true }) {
                Text("Restaurar defaults de ${section.labelEs}")
            }
            TextButton(onClick = {
                exportTitle = "Exportar ${section.labelEs} actual"
                exportText = profileStore.exportSectionSnapshotJson(
                    section, currentPrefs, currentExtras,
                )
            }) { Text("Exportar sección actual") }
            TextButton(onClick = {
                exportTitle = "Exportar respaldo completo actual"
                exportText = profileStore.exportCompleteSnapshotJson(
                    currentPrefs, currentExtras,
                )
            }) { Text("Exportar todo (actual)") }
            TextButton(onClick = {
                exportTitle = "Exportar perfiles guardados"
                exportText = profileStore.exportAllJson()
            }) { Text("Exportar guardados") }
            TextButton(onClick = { showImport = true }) {
                Text("Importar JSON")
            }
        }
        message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = LocalDesignTokens.current.semantic.accent,
            )
        }

        val sectionProfiles = profiles.filter { it.section == section }
        Text(
            "Guardados de ${section.labelEs} (${sectionProfiles.size})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        if (sectionProfiles.isEmpty()) {
            Text(
                "Todavía no hay perfiles de esta sección. Guarda el " +
                    "ajuste actual o importa un respaldo.",
                style = MaterialTheme.typography.bodySmall,
                color = LocalDesignTokens.current.mutedText,
            )
        }
        sectionProfiles.forEach { profile ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = LocalDesignTokens.current.glassCard
                        .copy(alpha = 0.55f),
                ),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        profile.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Actualizado: " +
                            dateFormat.format(Date(profile.updatedAtMs)),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalDesignTokens.current.mutedText,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(onClick = {
                            applyResult(
                                profile.applyTo(currentPrefs),
                                "Aplicado «${profile.name}» " +
                                    "(${section.labelEs})",
                            )
                        }) { Text("Aplicar") }
                        TextButton(onClick = {
                            profileStore.duplicate(profile.id)
                            refresh()
                            message = "Duplicado «${profile.name}»"
                        }) { Text("Duplicar") }
                        TextButton(onClick = {
                            renameTarget = profile
                            renameName = profile.name
                        }) { Text("Renombrar") }
                        TextButton(onClick = {
                            profileStore.updateSnapshot(
                                profile.id, currentPrefs, currentExtras,
                            )
                            refresh()
                            message = "«${profile.name}» actualizado " +
                                "con el ajuste actual"
                        }) { Text("Actualizar") }
                        TextButton(onClick = {
                            exportTitle = "Exportar «${profile.name}»"
                            exportText = profileStore
                                .exportProfileJson(profile.id) ?: ""
                        }) { Text("Exportar") }
                        TextButton(onClick = { deleteTarget = profile }) {
                            Text("Eliminar")
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Guardar perfil de ${section.labelEs}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Se guarda la foto actual solo de esta sección.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = createName,
                        onValueChange = { createName = it },
                        label = { Text("Nombre del perfil") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val created = profileStore.create(
                        createName, section, currentPrefs, currentExtras,
                    )
                    refresh()
                    showCreate = false
                    message = "Guardado «${created.name}» (${section.labelEs})"
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) {
                    Text("Cancelar")
                }
            },
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Renombrar perfil") },
            text = {
                OutlinedTextField(
                    value = renameName,
                    onValueChange = { renameName = it },
                    label = { Text("Nombre del perfil") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val renamed = profileStore.rename(target.id, renameName)
                    refresh()
                    renameTarget = null
                    message = if (renamed != null) {
                        "Renombrado a «${renamed.name}»"
                    } else "No se pudo renombrar"
                }) { Text("Renombrar") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancelar")
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Eliminar perfil") },
            text = {
                Text(
                    "Se elimina «${target.name}» (${target.section.labelEs}). " +
                        "Tu ajuste actual no cambia.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    profileStore.delete(target.id)
                    refresh()
                    deleteTarget = null
                    message = "Eliminado «${target.name}»"
                }) { Text("Eliminar") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancelar")
                }
            },
        )
    }

    if (restoreConfirm) {
        AlertDialog(
            onDismissRequest = { restoreConfirm = false },
            title = { Text("Restaurar defaults de ${section.labelEs}") },
            text = {
                Text(
                    "La sección ${section.labelEs} vuelve a los valores " +
                        "de fábrica. Las demás secciones no se tocan. " +
                        if (section == ProfileSection.LIBRARY) {
                            "Ojo: también se limpian las carpetas " +
                                "apartadas/elegidas."
                        } else {
                            "Si quieres conservar lo actual, guarda " +
                                "antes un perfil de esta sección."
                        },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    restoreConfirm = false
                    applyResult(
                        SectionProfileCodec.defaultsFor(section, currentPrefs),
                        "Defaults restaurados en ${section.labelEs}",
                    )
                }) { Text("Restaurar") }
            },
            dismissButton = {
                TextButton(onClick = { restoreConfirm = false }) {
                    Text("Cancelar")
                }
            },
        )
    }

    exportTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { exportTitle = null },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = exportText,
                        onValueChange = { },
                        label = { Text("JSON del respaldo") },
                        modifier = Modifier.fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        minLines = 4,
                        maxLines = 10,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(exportText))
                            message = "Respaldo copiado al portapapeles"
                        }) { Text("Copiar") }
                        TextButton(onClick = {
                            exportFileLauncher.launch(
                                "music-lyrics-respaldo.json",
                            )
                        }) { Text("Guardar en archivo") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { exportTitle = null }) {
                    Text("Cerrar")
                }
            },
        )
    }

    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = { Text("Importar perfiles") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Pega un JSON de un perfil o de un respaldo " +
                            "completo, o elige el archivo. Importar no " +
                            "aplica nada: los perfiles quedan guardados " +
                            "para aplicarlos cuando quieras.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        label = { Text("Pega aquí el JSON") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 8,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = !importReplace,
                            onClick = { importReplace = false },
                            label = { Text("Añadir a los guardados") },
                        )
                        FilterChip(
                            selected = importReplace,
                            onClick = { importReplace = true },
                            label = { Text("Sustituir todos") },
                        )
                    }
                    if (importReplace) {
                        Text(
                            "Ojo: se borran todos los perfiles guardados " +
                                "y quedan solo los del JSON.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    TextButton(onClick = {
                        importFileLauncher.launch(
                            arrayOf("application/json", "text/plain"),
                        )
                    }) { Text("Importar de archivo") }
                }
            },
            confirmButton = {
                TextButton(onClick = { doImport(importText) }) {
                    Text("Importar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImport = false }) {
                    Text("Cancelar")
                }
            },
        )
    }
}
