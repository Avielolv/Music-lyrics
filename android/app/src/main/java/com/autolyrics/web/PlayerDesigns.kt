package com.autolyrics.web

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ── Etapa 4 (evolución 2, Prioridad 3C): galería de diseños del reproductor ──
//
// Módulo autocontenido: solo depende de [Prefs] (Data.kt) y de Compose
// Material 3, que ya usa el resto de la app. No toca PlayerScreen ni
// Customization; expone la especificación de composición de cada diseño
// ([PlayerDesignSpec] vía [specFor]) y las miniaturas de la galería para
// que esas pantallas lo consuman cuando se integre.
//
// Cada diseño es una composición completa, no un cambio de color: posición,
// tamaño y forma de la portada, distribución y tamaño de controles, estilo
// de progreso, visualizador, panel de letras, esquinas, sombras/resplandor
// y fondo. La identidad elegida (C · Glass/Neón, prefs.identity == 2) es el
// diseño por defecto: [PlayerDesign.DEFAULT] = GLASSMORPHISM con acento neón.

/** Dónde va la portada dentro de la pantalla del reproductor. */
enum class CoverPosition {
    /** Portada grande centrada arriba (composición clásica). */
    CENTER_TOP,
    /** Portada mediana alineada a la izquierda, título debajo a la izquierda. */
    LEFT_TOP,
    /** Fila compacta: portada pequeña a la izquierda, título/artista a su derecha. */
    SMALL_LEFT_ROW,
    /** Portada a todo el ancho, pegada a los bordes, sin margen lateral. */
    FULL_BLEED,
    /** Portada circular tipo vinilo, centrada, con anillo de progreso alrededor. */
    CENTER_VINYL,
    /** Portada pequeña flotante sobre una tarjeta inferior con los controles. */
    FLOATING_OVER_CARD,
}

/** Forma de recorte de la portada. */
enum class CoverShapeKind { ROUNDED, CIRCLE, SQUARE, SQUIRCLE, ARCH }

/** Distribución de los controles de reproducción. */
enum class ControlsLayout {
    /** Fila centrada clásica: aleatorio, anterior, play, siguiente, repetir. */
    CENTERED_ROW,
    /** Fila repartida a todo el ancho (SpaceBetween). */
    SPREAD_ROW,
    /** Fila compacta alineada a la izquierda, botones pequeños. */
    COMPACT_LEFT,
    /** Controles dentro de una píldora flotante translúcida. */
    FLOATING_PILL,
    /** Barra inferior fija a todo el ancho, como consola de estudio. */
    BOTTOM_BAR,
    /** Play enorme centrado y secundarios debajo, en dos filas. */
    STACKED_HERO,
}

/** Estilo de la barra de progreso. */
enum class ProgressKind {
    SLIM_LINE, THICK_BAR, GRADIENT_GLOW, SEGMENTED, DOTS, WAVEFORM,
    CIRCULAR_AROUND_COVER, VU_METER,
}

/** Visualizador que acompaña a la reproducción (NONE = sin visualizador). */
enum class VisualizerKind { NONE, BARS, WAVE, CIRCULAR_RING, VU, SPECTRUM_LINE }

/** Cómo se presenta el panel de letras dentro del diseño. */
enum class LyricsPanelKind {
    /** Oculto tras el botón "Ver letras" (comportamiento actual). */
    HIDDEN_TOGGLE,
    /** Tarjeta de cristal bajo la portada con la línea actual. */
    GLASS_CARD,
    /** Hoja inferior que se expande sobre los controles. */
    BOTTOM_SHEET,
    /** Franja fina tipo ticker con la línea actual. */
    TICKER,
    /** Letras a pantalla completa sobre el fondo (Modo 1 inmersivo). */
    FULLSCREEN_OVERLAY,
    /** Bloque de texto editorial bajo el título, sin tarjeta. */
    INLINE_TEXT,
}

/** Fondo de la pantalla del reproductor. */
enum class PlayerBackgroundKind {
    SOLID, GRADIENT, AMOLED_BLACK, BLURRED_COVER, GLASS_GRADIENT,
    CINEMA_VIGNETTE, DYNAMIC_MATERIAL_YOU, STUDIO_DARK, PAPER_LIGHT,
}

/** Familia tipográfica sugerida por el diseño (la pref del usuario manda). */
enum class DesignFontKind { DEFAULT, SERIF, MONO, CURSIVE }

/**
 * Paleta propia del diseño en ARGB. Si [PlayerDesignSpec.useMaterialYouPalette]
 * es true, PlayerScreen debe ignorarla y usar los Design Tokens
 * (color dinámico del sistema); la paleta queda solo como respaldo para la
 * miniatura cuando no hay esquema dinámico disponible.
 */
data class DesignPalette(
    val primary: Int,
    val secondary: Int,
    val accent: Int,
    val background: Int,
    val surface: Int,
    val onSurface: Int,
) {
    fun primaryColor(): Color = Color(primary)
    fun secondaryColor(): Color = Color(secondary)
    fun accentColor(): Color = Color(accent)
    fun backgroundColor(): Color = Color(background)
    fun surfaceColor(): Color = Color(surface)
    fun onSurfaceColor(): Color = Color(onSurface)
}

/**
 * Especificación de composición ya resuelta de un diseño: es lo que
 * PlayerScreen consume para maquetar (tamaños en dp/sp, fracciones 0..1).
 * Se obtiene con [specFor], que aplica encima los ajustes explícitos del
 * usuario en [Prefs] (ver su documentación para la precedencia exacta).
 */
data class PlayerDesignSpec(
    val design: PlayerDesign,
    // Portada
    val coverPosition: CoverPosition,
    /** Ancho de la portada como fracción del ancho útil (0..1). */
    val coverWidthFraction: Float,
    val coverAspectRatio: Float,
    val coverShapeKind: CoverShapeKind,
    val coverCornerDp: Dp,
    val coverElevationDp: Dp,
    val coverBorderWidthDp: Dp,
    val coverRotationDeg: Float,
    // Título / artista
    val titleAlign: TextAlign,
    val titleSizeSp: Float,
    val artistSizeSp: Float,
    val titleWeight: Int,
    val fontKind: DesignFontKind,
    /** Mostrar la insignia de fidelidad bajo el artista. */
    val showFidelityBadge: Boolean,
    /** Mostrar la fila de chips (Ecualizador / Fidelidad / Avanzado / Letras). */
    val showActionChips: Boolean,
    // Controles
    val controlsLayout: ControlsLayout,
    val playButtonDp: Dp,
    val skipButtonDp: Dp,
    val playIconDp: Dp,
    val controlSpacingDp: Dp,
    val showShuffleRepeat: Boolean,
    /** Esquinas del botón play (50% ≈ círculo/píldora; valores bajos = cuadrado). */
    val playButtonCornerDp: Dp,
    /** Controles sobre tarjeta/píldora translúcida en vez de sueltos. */
    val controlsOnCard: Boolean,
    // Progreso
    val progressKind: ProgressKind,
    val progressHeightDp: Dp,
    val progressThumbDp: Dp,
    val showTimeLabels: Boolean,
    // Visualizador y letras
    val visualizerKind: VisualizerKind,
    val visualizerHeightDp: Dp,
    val visualizerBars: Int,
    val lyricsPanelKind: LyricsPanelKind,
    /** Opacidad de la tarjeta/panel de letras y controles (0..1). */
    val panelAlpha: Float,
    // Marco general
    val cardCornerDp: Dp,
    val borderWidthDp: Dp,
    val shadowElevationDp: Dp,
    /** Resplandor neón alrededor de portada/play (0 = sin resplandor). */
    val glowDp: Dp,
    val backgroundKind: PlayerBackgroundKind,
    /** Oscurecimiento sobre fondo de portada difuminada (0..0.9). */
    val bgDarken: Float,
    val bgBlurDp: Dp,
    val horizontalPaddingDp: Dp,
    val verticalSpacingDp: Dp,
    val palette: DesignPalette,
    val useMaterialYouPalette: Boolean,
) {
    /** Forma Compose de la portada según [coverShapeKind] y [coverCornerDp]. */
    fun coverShape(): Shape = when (coverShapeKind) {
        CoverShapeKind.CIRCLE -> CircleShape
        CoverShapeKind.SQUARE -> RoundedCornerShape(coverCornerDp)
        CoverShapeKind.ROUNDED -> RoundedCornerShape(coverCornerDp)
        CoverShapeKind.SQUIRCLE -> RoundedCornerShape(percent = 32)
        // Arco: esquinas superiores muy redondas, inferiores casi rectas.
        CoverShapeKind.ARCH -> RoundedCornerShape(
            topStart = coverCornerDp, topEnd = coverCornerDp,
            bottomStart = 8.dp, bottomEnd = 8.dp,
        )
    }

    fun playButtonShape(): Shape = RoundedCornerShape(playButtonCornerDp)

    fun fontFamily(): FontFamily = when (fontKind) {
        DesignFontKind.SERIF -> FontFamily.Serif
        DesignFontKind.MONO -> FontFamily.Monospace
        DesignFontKind.CURSIVE -> FontFamily.Cursive
        DesignFontKind.DEFAULT -> FontFamily.Default
    }

    /**
     * Degradado de fondo del diseño. Para BLURRED_COVER / CINEMA_VIGNETTE
     * PlayerScreen dibuja además la portada difuminada o la viñeta encima;
     * este pincel es la base. Si [useMaterialYouPalette], se devuelve el
     * degradado del esquema Material actual.
     */
    @Composable
    fun backgroundBrush(): Brush {
        val tokens = LocalDesignTokens.current
        return when {
            useMaterialYouPalette -> Brush.verticalGradient(
                listOf(tokens.semantic.gradientStart, tokens.semantic.background),
            )
            backgroundKind == PlayerBackgroundKind.AMOLED_BLACK ->
                Brush.verticalGradient(listOf(Color.Black, Color.Black))
            backgroundKind == PlayerBackgroundKind.SOLID ||
                backgroundKind == PlayerBackgroundKind.PAPER_LIGHT ||
                backgroundKind == PlayerBackgroundKind.STUDIO_DARK ->
                Brush.verticalGradient(
                    listOf(palette.backgroundColor(), palette.backgroundColor()),
                )
            else -> Brush.verticalGradient(
                listOf(palette.surfaceColor(), palette.backgroundColor()),
            )
        }
    }
}

/**
 * Catálogo de diseños del reproductor (Prioridad 3C). El [id] es estable:
 * es el valor que se persistirá en la nueva pref `playerDesign` (Int), así
 * que no debe reutilizarse ni reordenarse aunque cambie el orden de la
 * galería. El orden de declaración es el orden de la galería, con el
 * diseño por defecto (Glass/Neón) primero.
 */
enum class PlayerDesign(val id: Int, val label: String, val description: String) {
    GLASSMORPHISM(
        0, "Glassmorphism · Neón",
        "Identidad C elegida: cristal translúcido, acento neón y resplandor suave.",
    ),
    NEON(
        1, "Neón",
        "Oscuro con bordes y progreso brillantes, visualizador de barras.",
    ),
    MINIMALISTA(
        2, "Minimalista",
        "Portada pequeña, mucho aire, controles compactos y sin adornos.",
    ),
    HIFI_PROFESIONAL(
        3, "Hi-Fi profesional",
        "Consola técnica: VU, datos de fidelidad y controles precisos.",
    ),
    RETRO(
        4, "Retro",
        "Vinilo circular girando, tipografía serif y tonos cálidos.",
    ),
    FUTURISTA(
        5, "Futurista",
        "Portada en arco, anillo circular y controles en píldora flotante.",
    ),
    AMOLED(
        6, "AMOLED",
        "Negro puro para ahorrar batería, acento mínimo y sin sombras.",
    ),
    MATERIAL_YOU(
        7, "Material You",
        "Color dinámico de tu fondo de pantalla y formas muy redondas.",
    ),
    ESTUDIO(
        8, "Estudio",
        "Barra inferior de consola, medidores y tipografía monoespaciada.",
    ),
    CLASICO(
        9, "Clásico",
        "Portada cuadrada grande y controles centrados de siempre.",
    ),
    CINEMATOGRAFICO(
        10, "Cinematográfico",
        "Portada a pantalla completa, viñeta y letras sobre la imagen.",
    ),
    ;

    companion object {
        /** Diseño por defecto: Identidad C (Glass/Neón). */
        val DEFAULT: PlayerDesign = GLASSMORPHISM

        /** Resuelve el id persistido; valores desconocidos caen al defecto. */
        fun fromId(id: Int?): PlayerDesign =
            entries.firstOrNull { it.id == id } ?: DEFAULT

        /** Resuelve el nombre persistido (p. ej. desde un perfil JSON). */
        fun fromName(name: String?): PlayerDesign =
            entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

// ── Especificación base de cada diseño ──────────────────────────────────────
// Valores de composición puros, sin ajustes del usuario. specFor() los
// adapta con Prefs; no leer esta tabla directamente desde la UI.

private fun baseSpec(design: PlayerDesign): PlayerDesignSpec = when (design) {
    PlayerDesign.GLASSMORPHISM -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.CENTER_TOP,
        coverWidthFraction = 0.86f, coverAspectRatio = 1f,
        coverShapeKind = CoverShapeKind.SQUIRCLE, coverCornerDp = 32.dp,
        coverElevationDp = 18.dp, coverBorderWidthDp = 1.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Center, titleSizeSp = 24f, artistSizeSp = 15f,
        titleWeight = 700, fontKind = DesignFontKind.DEFAULT,
        showFidelityBadge = true, showActionChips = true,
        controlsLayout = ControlsLayout.FLOATING_PILL,
        playButtonDp = 72.dp, skipButtonDp = 52.dp, playIconDp = 40.dp,
        controlSpacingDp = 12.dp, showShuffleRepeat = true,
        playButtonCornerDp = 36.dp, controlsOnCard = true,
        progressKind = ProgressKind.GRADIENT_GLOW, progressHeightDp = 6.dp,
        progressThumbDp = 16.dp, showTimeLabels = true,
        visualizerKind = VisualizerKind.BARS, visualizerHeightDp = 44.dp,
        visualizerBars = 28,
        lyricsPanelKind = LyricsPanelKind.GLASS_CARD, panelAlpha = 0.55f,
        cardCornerDp = 28.dp, borderWidthDp = 1.dp, shadowElevationDp = 12.dp,
        glowDp = 16.dp, backgroundKind = PlayerBackgroundKind.GLASS_GRADIENT,
        bgDarken = 0.45f, bgBlurDp = 48.dp,
        horizontalPaddingDp = 24.dp, verticalSpacingDp = 14.dp,
        // Paleta Identidad C ya usada en MainActivity / Prefs (Etapa 3).
        palette = DesignPalette(
            primary = 0xFFB388FF.toInt(), secondary = 0xFF7C4DFF.toInt(),
            accent = 0xFF00E5FF.toInt(), background = 0xFF120826.toInt(),
            surface = 0xFF1E1238.toInt(), onSurface = 0xFFF5F0FF.toInt(),
        ),
        useMaterialYouPalette = false,
    )
    PlayerDesign.NEON -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.CENTER_TOP,
        coverWidthFraction = 0.8f, coverAspectRatio = 1f,
        coverShapeKind = CoverShapeKind.ROUNDED, coverCornerDp = 20.dp,
        coverElevationDp = 0.dp, coverBorderWidthDp = 2.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Center, titleSizeSp = 23f, artistSizeSp = 14f,
        titleWeight = 800, fontKind = DesignFontKind.DEFAULT,
        showFidelityBadge = true, showActionChips = true,
        controlsLayout = ControlsLayout.CENTERED_ROW,
        playButtonDp = 76.dp, skipButtonDp = 54.dp, playIconDp = 42.dp,
        controlSpacingDp = 14.dp, showShuffleRepeat = true,
        playButtonCornerDp = 38.dp, controlsOnCard = false,
        progressKind = ProgressKind.GRADIENT_GLOW, progressHeightDp = 5.dp,
        progressThumbDp = 18.dp, showTimeLabels = true,
        visualizerKind = VisualizerKind.BARS, visualizerHeightDp = 56.dp,
        visualizerBars = 32,
        lyricsPanelKind = LyricsPanelKind.TICKER, panelAlpha = 0.35f,
        cardCornerDp = 20.dp, borderWidthDp = 2.dp, shadowElevationDp = 0.dp,
        glowDp = 24.dp, backgroundKind = PlayerBackgroundKind.GRADIENT,
        bgDarken = 0.6f, bgBlurDp = 32.dp,
        horizontalPaddingDp = 22.dp, verticalSpacingDp = 12.dp,
        palette = DesignPalette(
            primary = 0xFF00E5FF.toInt(), secondary = 0xFFD500F9.toInt(),
            accent = 0xFF76FF03.toInt(), background = 0xFF050510.toInt(),
            surface = 0xFF10102A.toInt(), onSurface = 0xFFE8F6FF.toInt(),
        ),
        useMaterialYouPalette = false,
    )
    PlayerDesign.MINIMALISTA -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.SMALL_LEFT_ROW,
        coverWidthFraction = 0.32f, coverAspectRatio = 1f,
        coverShapeKind = CoverShapeKind.ROUNDED, coverCornerDp = 12.dp,
        coverElevationDp = 0.dp, coverBorderWidthDp = 0.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Start, titleSizeSp = 20f, artistSizeSp = 14f,
        titleWeight = 600, fontKind = DesignFontKind.DEFAULT,
        showFidelityBadge = false, showActionChips = false,
        controlsLayout = ControlsLayout.COMPACT_LEFT,
        playButtonDp = 56.dp, skipButtonDp = 44.dp, playIconDp = 32.dp,
        controlSpacingDp = 8.dp, showShuffleRepeat = false,
        playButtonCornerDp = 28.dp, controlsOnCard = false,
        progressKind = ProgressKind.SLIM_LINE, progressHeightDp = 2.dp,
        progressThumbDp = 10.dp, showTimeLabels = true,
        visualizerKind = VisualizerKind.NONE, visualizerHeightDp = 0.dp,
        visualizerBars = 0,
        lyricsPanelKind = LyricsPanelKind.INLINE_TEXT, panelAlpha = 0f,
        cardCornerDp = 12.dp, borderWidthDp = 0.dp, shadowElevationDp = 0.dp,
        glowDp = 0.dp, backgroundKind = PlayerBackgroundKind.SOLID,
        bgDarken = 0f, bgBlurDp = 0.dp,
        horizontalPaddingDp = 28.dp, verticalSpacingDp = 20.dp,
        palette = DesignPalette(
            primary = 0xFFE8E8E8.toInt(), secondary = 0xFF9E9E9E.toInt(),
            accent = 0xFFFFFFFF.toInt(), background = 0xFF101010.toInt(),
            surface = 0xFF1A1A1A.toInt(), onSurface = 0xFFF2F2F2.toInt(),
        ),
        useMaterialYouPalette = false,
    )
    PlayerDesign.HIFI_PROFESIONAL -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.LEFT_TOP,
        coverWidthFraction = 0.62f, coverAspectRatio = 1f,
        coverShapeKind = CoverShapeKind.SQUARE, coverCornerDp = 6.dp,
        coverElevationDp = 8.dp, coverBorderWidthDp = 1.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Start, titleSizeSp = 22f, artistSizeSp = 14f,
        titleWeight = 700, fontKind = DesignFontKind.MONO,
        showFidelityBadge = true, showActionChips = true,
        controlsLayout = ControlsLayout.SPREAD_ROW,
        playButtonDp = 68.dp, skipButtonDp = 52.dp, playIconDp = 38.dp,
        controlSpacingDp = 10.dp, showShuffleRepeat = true,
        playButtonCornerDp = 10.dp, controlsOnCard = true,
        progressKind = ProgressKind.VU_METER, progressHeightDp = 8.dp,
        progressThumbDp = 14.dp, showTimeLabels = true,
        visualizerKind = VisualizerKind.VU, visualizerHeightDp = 48.dp,
        visualizerBars = 24,
        lyricsPanelKind = LyricsPanelKind.HIDDEN_TOGGLE, panelAlpha = 0.9f,
        cardCornerDp = 10.dp, borderWidthDp = 1.dp, shadowElevationDp = 6.dp,
        glowDp = 0.dp, backgroundKind = PlayerBackgroundKind.STUDIO_DARK,
        bgDarken = 0.5f, bgBlurDp = 0.dp,
        horizontalPaddingDp = 20.dp, verticalSpacingDp = 10.dp,
        palette = DesignPalette(
            primary = 0xFFFFB300.toInt(), secondary = 0xFF8D9EAE.toInt(),
            accent = 0xFFFF5722.toInt(), background = 0xFF0D0F12.toInt(),
            surface = 0xFF161A1F.toInt(), onSurface = 0xFFE8EDF2.toInt(),
        ),
        useMaterialYouPalette = false,
    )
    PlayerDesign.RETRO -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.CENTER_VINYL,
        coverWidthFraction = 0.78f, coverAspectRatio = 1f,
        coverShapeKind = CoverShapeKind.CIRCLE, coverCornerDp = 0.dp,
        coverElevationDp = 14.dp, coverBorderWidthDp = 3.dp, coverRotationDeg = -2f,
        titleAlign = TextAlign.Center, titleSizeSp = 25f, artistSizeSp = 15f,
        titleWeight = 700, fontKind = DesignFontKind.SERIF,
        showFidelityBadge = false, showActionChips = true,
        controlsLayout = ControlsLayout.CENTERED_ROW,
        playButtonDp = 70.dp, skipButtonDp = 50.dp, playIconDp = 38.dp,
        controlSpacingDp = 16.dp, showShuffleRepeat = true,
        playButtonCornerDp = 35.dp, controlsOnCard = false,
        progressKind = ProgressKind.CIRCULAR_AROUND_COVER, progressHeightDp = 4.dp,
        progressThumbDp = 12.dp, showTimeLabels = true,
        visualizerKind = VisualizerKind.WAVE, visualizerHeightDp = 32.dp,
        visualizerBars = 24,
        lyricsPanelKind = LyricsPanelKind.INLINE_TEXT, panelAlpha = 0.85f,
        cardCornerDp = 16.dp, borderWidthDp = 1.dp, shadowElevationDp = 10.dp,
        glowDp = 0.dp, backgroundKind = PlayerBackgroundKind.PAPER_LIGHT,
        bgDarken = 0.25f, bgBlurDp = 0.dp,
        horizontalPaddingDp = 26.dp, verticalSpacingDp = 14.dp,
        palette = DesignPalette(
            primary = 0xFF9C6644.toInt(), secondary = 0xFFC9A86A.toInt(),
            accent = 0xFFB23A2E.toInt(), background = 0xFFF3EAD9.toInt(),
            surface = 0xFFFFFBF2.toInt(), onSurface = 0xFF2B1D12.toInt(),
        ),
        useMaterialYouPalette = false,
    )
    PlayerDesign.FUTURISTA -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.CENTER_TOP,
        coverWidthFraction = 0.74f, coverAspectRatio = 0.86f,
        coverShapeKind = CoverShapeKind.ARCH, coverCornerDp = 120.dp,
        coverElevationDp = 0.dp, coverBorderWidthDp = 1.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Center, titleSizeSp = 24f, artistSizeSp = 14f,
        titleWeight = 800, fontKind = DesignFontKind.DEFAULT,
        showFidelityBadge = true, showActionChips = false,
        controlsLayout = ControlsLayout.FLOATING_PILL,
        playButtonDp = 78.dp, skipButtonDp = 52.dp, playIconDp = 44.dp,
        controlSpacingDp = 18.dp, showShuffleRepeat = true,
        playButtonCornerDp = 39.dp, controlsOnCard = true,
        progressKind = ProgressKind.DOTS, progressHeightDp = 6.dp,
        progressThumbDp = 14.dp, showTimeLabels = false,
        visualizerKind = VisualizerKind.CIRCULAR_RING, visualizerHeightDp = 40.dp,
        visualizerBars = 36,
        lyricsPanelKind = LyricsPanelKind.BOTTOM_SHEET, panelAlpha = 0.65f,
        cardCornerDp = 36.dp, borderWidthDp = 1.dp, shadowElevationDp = 0.dp,
        glowDp = 20.dp, backgroundKind = PlayerBackgroundKind.BLURRED_COVER,
        bgDarken = 0.55f, bgBlurDp = 64.dp,
        horizontalPaddingDp = 24.dp, verticalSpacingDp = 16.dp,
        palette = DesignPalette(
            primary = 0xFF69F0AE.toInt(), secondary = 0xFF00B0FF.toInt(),
            accent = 0xFFB388FF.toInt(), background = 0xFF04121A.toInt(),
            surface = 0xFF0A2432.toInt(), onSurface = 0xFFE0F7FA.toInt(),
        ),
        useMaterialYouPalette = false,
    )
    PlayerDesign.AMOLED -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.CENTER_TOP,
        coverWidthFraction = 0.82f, coverAspectRatio = 1f,
        coverShapeKind = CoverShapeKind.ROUNDED, coverCornerDp = 16.dp,
        coverElevationDp = 0.dp, coverBorderWidthDp = 0.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Center, titleSizeSp = 22f, artistSizeSp = 14f,
        titleWeight = 600, fontKind = DesignFontKind.DEFAULT,
        showFidelityBadge = false, showActionChips = true,
        controlsLayout = ControlsLayout.CENTERED_ROW,
        playButtonDp = 72.dp, skipButtonDp = 52.dp, playIconDp = 40.dp,
        controlSpacingDp = 12.dp, showShuffleRepeat = true,
        playButtonCornerDp = 36.dp, controlsOnCard = false,
        progressKind = ProgressKind.SLIM_LINE, progressHeightDp = 3.dp,
        progressThumbDp = 12.dp, showTimeLabels = true,
        visualizerKind = VisualizerKind.SPECTRUM_LINE, visualizerHeightDp = 28.dp,
        visualizerBars = 32,
        lyricsPanelKind = LyricsPanelKind.HIDDEN_TOGGLE, panelAlpha = 0f,
        cardCornerDp = 16.dp, borderWidthDp = 0.dp, shadowElevationDp = 0.dp,
        glowDp = 0.dp, backgroundKind = PlayerBackgroundKind.AMOLED_BLACK,
        bgDarken = 0.9f, bgBlurDp = 0.dp,
        horizontalPaddingDp = 24.dp, verticalSpacingDp = 12.dp,
        palette = DesignPalette(
            primary = 0xFFB388FF.toInt(), secondary = 0xFF7C4DFF.toInt(),
            accent = 0xFF00E5FF.toInt(), background = 0xFF000000.toInt(),
            surface = 0xFF0A0A0A.toInt(), onSurface = 0xFFFFFFFF.toInt(),
        ),
        useMaterialYouPalette = false,
    )
    PlayerDesign.MATERIAL_YOU -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.CENTER_TOP,
        coverWidthFraction = 0.88f, coverAspectRatio = 1f,
        coverShapeKind = CoverShapeKind.SQUIRCLE, coverCornerDp = 40.dp,
        coverElevationDp = 6.dp, coverBorderWidthDp = 0.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Center, titleSizeSp = 24f, artistSizeSp = 15f,
        titleWeight = 700, fontKind = DesignFontKind.DEFAULT,
        showFidelityBadge = true, showActionChips = true,
        controlsLayout = ControlsLayout.STACKED_HERO,
        playButtonDp = 84.dp, skipButtonDp = 56.dp, playIconDp = 46.dp,
        controlSpacingDp = 16.dp, showShuffleRepeat = true,
        playButtonCornerDp = 28.dp, controlsOnCard = false,
        progressKind = ProgressKind.THICK_BAR, progressHeightDp = 10.dp,
        progressThumbDp = 20.dp, showTimeLabels = true,
        visualizerKind = VisualizerKind.WAVE, visualizerHeightDp = 36.dp,
        visualizerBars = 24,
        lyricsPanelKind = LyricsPanelKind.GLASS_CARD, panelAlpha = 0.8f,
        cardCornerDp = 32.dp, borderWidthDp = 0.dp, shadowElevationDp = 4.dp,
        glowDp = 0.dp, backgroundKind = PlayerBackgroundKind.DYNAMIC_MATERIAL_YOU,
        bgDarken = 0.35f, bgBlurDp = 40.dp,
        horizontalPaddingDp = 24.dp, verticalSpacingDp = 14.dp,
        // Respaldo si no hay color dinámico; con dinámico manda el esquema.
        palette = DesignPalette(
            primary = 0xFFD0BCFF.toInt(), secondary = 0xFFCCC2DC.toInt(),
            accent = 0xFFEFB8C8.toInt(), background = 0xFF141218.toInt(),
            surface = 0xFF211F26.toInt(), onSurface = 0xFFE6E0E9.toInt(),
        ),
        useMaterialYouPalette = true,
    )
    PlayerDesign.ESTUDIO -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.SMALL_LEFT_ROW,
        coverWidthFraction = 0.36f, coverAspectRatio = 1f,
        coverShapeKind = CoverShapeKind.SQUARE, coverCornerDp = 4.dp,
        coverElevationDp = 4.dp, coverBorderWidthDp = 1.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Start, titleSizeSp = 19f, artistSizeSp = 13f,
        titleWeight = 700, fontKind = DesignFontKind.MONO,
        showFidelityBadge = true, showActionChips = true,
        controlsLayout = ControlsLayout.BOTTOM_BAR,
        playButtonDp = 60.dp, skipButtonDp = 46.dp, playIconDp = 34.dp,
        controlSpacingDp = 10.dp, showShuffleRepeat = true,
        playButtonCornerDp = 8.dp, controlsOnCard = true,
        progressKind = ProgressKind.SEGMENTED, progressHeightDp = 8.dp,
        progressThumbDp = 12.dp, showTimeLabels = true,
        visualizerKind = VisualizerKind.BARS, visualizerHeightDp = 64.dp,
        visualizerBars = 40,
        lyricsPanelKind = LyricsPanelKind.TICKER, panelAlpha = 0.95f,
        cardCornerDp = 8.dp, borderWidthDp = 1.dp, shadowElevationDp = 8.dp,
        glowDp = 0.dp, backgroundKind = PlayerBackgroundKind.STUDIO_DARK,
        bgDarken = 0.5f, bgBlurDp = 0.dp,
        horizontalPaddingDp = 16.dp, verticalSpacingDp = 8.dp,
        palette = DesignPalette(
            primary = 0xFF26A69A.toInt(), secondary = 0xFF78909C.toInt(),
            accent = 0xFFFFCA28.toInt(), background = 0xFF0B0E11.toInt(),
            surface = 0xFF151B20.toInt(), onSurface = 0xFFECEFF1.toInt(),
        ),
        useMaterialYouPalette = false,
    )
    PlayerDesign.CLASICO -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.CENTER_TOP,
        coverWidthFraction = 0.92f, coverAspectRatio = 1f,
        coverShapeKind = CoverShapeKind.SQUARE, coverCornerDp = 8.dp,
        coverElevationDp = 20.dp, coverBorderWidthDp = 0.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Center, titleSizeSp = 23f, artistSizeSp = 15f,
        titleWeight = 700, fontKind = DesignFontKind.SERIF,
        showFidelityBadge = false, showActionChips = true,
        controlsLayout = ControlsLayout.CENTERED_ROW,
        playButtonDp = 74.dp, skipButtonDp = 54.dp, playIconDp = 42.dp,
        controlSpacingDp = 14.dp, showShuffleRepeat = true,
        playButtonCornerDp = 37.dp, controlsOnCard = false,
        progressKind = ProgressKind.THICK_BAR, progressHeightDp = 6.dp,
        progressThumbDp = 16.dp, showTimeLabels = true,
        visualizerKind = VisualizerKind.NONE, visualizerHeightDp = 0.dp,
        visualizerBars = 0,
        lyricsPanelKind = LyricsPanelKind.HIDDEN_TOGGLE, panelAlpha = 1f,
        cardCornerDp = 12.dp, borderWidthDp = 1.dp, shadowElevationDp = 14.dp,
        glowDp = 0.dp, backgroundKind = PlayerBackgroundKind.GRADIENT,
        bgDarken = 0.4f, bgBlurDp = 24.dp,
        horizontalPaddingDp = 24.dp, verticalSpacingDp = 14.dp,
        palette = DesignPalette(
            primary = 0xFF8E6E3E.toInt(), secondary = 0xFF5D4037.toInt(),
            accent = 0xFFC9A86A.toInt(), background = 0xFF1B1410.toInt(),
            surface = 0xFF2A1F18.toInt(), onSurface = 0xFFF3EAD9.toInt(),
        ),
        useMaterialYouPalette = false,
    )
    PlayerDesign.CINEMATOGRAFICO -> PlayerDesignSpec(
        design = design,
        coverPosition = CoverPosition.FULL_BLEED,
        coverWidthFraction = 1f, coverAspectRatio = 0.78f,
        coverShapeKind = CoverShapeKind.SQUARE, coverCornerDp = 0.dp,
        coverElevationDp = 0.dp, coverBorderWidthDp = 0.dp, coverRotationDeg = 0f,
        titleAlign = TextAlign.Center, titleSizeSp = 26f, artistSizeSp = 15f,
        titleWeight = 800, fontKind = DesignFontKind.DEFAULT,
        showFidelityBadge = false, showActionChips = false,
        controlsLayout = ControlsLayout.FLOATING_PILL,
        playButtonDp = 70.dp, skipButtonDp = 50.dp, playIconDp = 40.dp,
        controlSpacingDp = 14.dp, showShuffleRepeat = true,
        playButtonCornerDp = 35.dp, controlsOnCard = true,
        progressKind = ProgressKind.WAVEFORM, progressHeightDp = 28.dp,
        progressThumbDp = 0.dp, showTimeLabels = false,
        visualizerKind = VisualizerKind.NONE, visualizerHeightDp = 0.dp,
        visualizerBars = 0,
        lyricsPanelKind = LyricsPanelKind.FULLSCREEN_OVERLAY, panelAlpha = 0.45f,
        cardCornerDp = 24.dp, borderWidthDp = 0.dp, shadowElevationDp = 0.dp,
        glowDp = 0.dp, backgroundKind = PlayerBackgroundKind.CINEMA_VIGNETTE,
        bgDarken = 0.65f, bgBlurDp = 24.dp,
        horizontalPaddingDp = 20.dp, verticalSpacingDp = 12.dp,
        palette = DesignPalette(
            primary = 0xFFFFFFFF.toInt(), secondary = 0xFFB0BEC5.toInt(),
            accent = 0xFFFFD54F.toInt(), background = 0xFF000000.toInt(),
            surface = 0xFF111111.toInt(), onSurface = 0xFFFFFFFF.toInt(),
        ),
        useMaterialYouPalette = false,
    )
}

/**
 * Especificación final de [design] con los ajustes explícitos del usuario
 * de [prefs] aplicados encima. Precedencia (lo que el usuario ya tocó en el
 * Centro de personalización no lo pisa el diseño):
 * - `coverScale` multiplica el ancho de portada del diseño.
 * - `coverShape` (Etapa 3) solo sustituye la forma si el diseño no impone
 *   una propia distintiva (círculo vinilo / arco / squircle se respetan).
 * - `controlSize` escala play/siguiente (0 compacto, 1 normal, 2 grande) y
 *   `controlSpacing` manda si es mayor que el del diseño.
 * - `showShuffleRepeat` y `visualizerEnabled` pueden apagar lo del diseño,
 *   nunca encender lo que el diseño no tiene (p. ej. Minimalista sin
 *   visualizador aunque la pref esté activa).
 * - `progressStyle` 1/2 (acento/fina) afina grosor sin cambiar el tipo.
 * - `useCustomTheme` sustituye la paleta por los roles theme* de Etapa 3;
 *   el diseño Material You conserva el color dinámico salvo tema propio.
 * - `bgDarken`/`bgBlurDp` mandan sobre el fondo difuminado del diseño.
 * - `animationMode` 2 (sin animaciones) apaga el resplandor animado.
 */
fun specFor(design: PlayerDesign, prefs: Prefs = Prefs()): PlayerDesignSpec {
    val base = baseSpec(design)
    val controlScale = when (prefs.controlSize) {
        0 -> 0.85f
        2 -> 1.18f
        else -> 1f
    }
    val distinctiveShape = base.coverShapeKind in setOf(
        CoverShapeKind.CIRCLE, CoverShapeKind.ARCH, CoverShapeKind.SQUIRCLE,
    )
    val shapeFromPrefs = when (prefs.coverShape) {
        1 -> CoverShapeKind.CIRCLE
        2 -> CoverShapeKind.SQUARE
        3 -> CoverShapeKind.SQUIRCLE
        else -> CoverShapeKind.ROUNDED
    }
    return base.copy(
        coverWidthFraction = (base.coverWidthFraction *
            prefs.coverScale.coerceIn(0.6f, 1f)).coerceIn(0.2f, 1f),
        coverShapeKind = if (distinctiveShape) base.coverShapeKind else shapeFromPrefs,
        playButtonDp = base.playButtonDp * controlScale,
        skipButtonDp = base.skipButtonDp * controlScale,
        playIconDp = base.playIconDp * controlScale,
        controlSpacingDp = maxOf(
            base.controlSpacingDp, prefs.controlSpacing.coerceIn(0, 32).dp,
        ),
        showShuffleRepeat = base.showShuffleRepeat && prefs.showShuffleRepeat,
        progressHeightDp = when (prefs.progressStyle) {
            2 -> (base.progressHeightDp * 0.55f).coerceAtLeast(2.dp)
            else -> base.progressHeightDp
        },
        visualizerKind = if (prefs.visualizerEnabled) base.visualizerKind
            else VisualizerKind.NONE,
        glowDp = if (prefs.animationMode == 2) 0.dp else base.glowDp,
        bgDarken = if (base.backgroundKind == PlayerBackgroundKind.BLURRED_COVER ||
            base.backgroundKind == PlayerBackgroundKind.CINEMA_VIGNETTE
        ) prefs.bgDarken.coerceIn(0f, 0.9f) else base.bgDarken,
        bgBlurDp = if (base.backgroundKind == PlayerBackgroundKind.BLURRED_COVER
        ) prefs.bgBlurDp.coerceIn(0, 80).dp else base.bgBlurDp,
        // Bloque 1: con tema propio la paleta sale de los tokens
        // Global->Reproductor (override de pantalla incluido), no de
        // prefs.theme* sueltos. Sin tema propio manda el preset del diseño.
        palette = if (prefs.useCustomTheme) {
            val sem = designTokensFrom(prefs, TokenScreen.REPRODUCTOR).semantic
            DesignPalette(
                primary = sem.primary.toArgb(), secondary = sem.secondary.toArgb(),
                accent = sem.accent.toArgb(), background = sem.background.toArgb(),
                surface = sem.surface.toArgb(), onSurface = sem.text.toArgb(),
            )
        } else base.palette,
        useMaterialYouPalette = base.useMaterialYouPalette && !prefs.useCustomTheme,
    )
}

/** Atajo para cuando solo se tiene el id persistido en la pref. */
fun specForId(designId: Int?, prefs: Prefs = Prefs()): PlayerDesignSpec =
    specFor(PlayerDesign.fromId(designId), prefs)

// ── Miniaturas de la galería ────────────────────────────────────────────────
// La vista previa se dibuja desde la PlayerDesignSpec (no desde ifs por
// diseño): si cambia la tabla de composición, la miniatura cambia sola.
// Es estática a propósito: no carga portadas ni niveles de audio reales.

// Alturas fijas del visualizador de la miniatura (deterministas, 0..1).
private val PreviewBars = listOf(
    0.35f, 0.6f, 0.45f, 0.85f, 0.55f, 1f, 0.7f, 0.4f,
    0.9f, 0.5f, 0.75f, 0.3f, 0.65f, 0.95f, 0.5f, 0.8f,
    0.42f, 0.68f, 0.38f, 0.88f, 0.58f, 0.72f, 0.33f, 0.62f,
)

@Composable
private fun PreviewCover(spec: PlayerDesignSpec, modifier: Modifier = Modifier) {
    val palette = spec.palette
    Box(
        modifier = modifier
            .rotate(spec.coverRotationDeg)
            .shadow(spec.coverElevationDp * 0.4f, spec.coverShape())
            .clip(spec.coverShape())
            .background(
                Brush.linearGradient(
                    listOf(palette.primaryColor(), palette.secondaryColor(),
                        palette.accentColor()),
                ),
            )
            .then(
                if (spec.coverBorderWidthDp > 0.dp) Modifier.border(
                    spec.coverBorderWidthDp, palette.accentColor(), spec.coverShape(),
                ) else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (spec.coverShapeKind == CoverShapeKind.CIRCLE) {
            // Surcos del vinilo + etiqueta central.
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                listOf(0.92f, 0.78f, 0.64f).forEach { f ->
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.35f),
                        radius = r * f, style = Stroke(width = 2f),
                    )
                }
                drawCircle(color = palette.accentColor(), radius = r * 0.3f)
                drawCircle(color = palette.backgroundColor(), radius = r * 0.08f)
            }
        } else {
            Icon(
                Icons.Filled.MusicNote, contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(28.dp),
            )
        }
        if (spec.progressKind == ProgressKind.CIRCULAR_AROUND_COVER) {
            Canvas(Modifier.fillMaxSize().padding(2.dp)) {
                drawArc(
                    color = palette.accentColor(), startAngle = -90f,
                    sweepAngle = 150f, useCenter = false,
                    style = Stroke(width = 5f, cap = StrokeCap.Round),
                )
            }
        }
    }
}

@Composable
private fun PreviewVisualizer(spec: PlayerDesignSpec) {
    if (spec.visualizerKind == VisualizerKind.NONE) return
    val palette = spec.palette
    val height = (spec.visualizerHeightDp * 0.45f).coerceIn(10.dp, 30.dp)
    when (spec.visualizerKind) {
        VisualizerKind.WAVE, VisualizerKind.SPECTRUM_LINE -> Canvas(
            Modifier.fillMaxWidth().height(height),
        ) {
            val step = size.width / (PreviewBars.size - 1)
            var prev = Offset(0f, size.height * (1f - PreviewBars.first()))
            PreviewBars.drop(1).forEachIndexed { i, v ->
                val next = Offset((i + 1) * step, size.height * (1f - v))
                drawLine(palette.accentColor(), prev, next, strokeWidth = 3f,
                    cap = StrokeCap.Round)
                prev = next
            }
        }
        VisualizerKind.VU -> Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(0.72f, 0.58f).forEach { level ->
                Box(
                    Modifier.fillMaxWidth().height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(palette.surfaceColor()),
                ) {
                    Box(
                        Modifier.fillMaxWidth(level).fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(palette.primaryColor(),
                                        palette.accentColor()),
                                ),
                            ),
                    )
                }
            }
        }
        else -> Row(
            Modifier.fillMaxWidth().height(height),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            val count = spec.visualizerBars.coerceIn(8, 24)
            repeat(count) { i ->
                val v = PreviewBars[i % PreviewBars.size]
                Box(
                    Modifier.width(3.dp).fillMaxHeight(v.coerceIn(0.12f, 1f))
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(palette.accentColor(), palette.primaryColor()),
                            ),
                        ),
                )
            }
        }
    }
}

@Composable
private fun PreviewProgress(spec: PlayerDesignSpec) {
    val palette = spec.palette
    val fraction = 0.42f
    when (spec.progressKind) {
        ProgressKind.CIRCULAR_AROUND_COVER -> Unit // va sobre la portada
        ProgressKind.DOTS -> Row(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            repeat(18) { i ->
                Box(
                    Modifier.size(if (i == 7) 7.dp else 4.dp).clip(CircleShape)
                        .background(
                            if (i <= 7) palette.accentColor()
                            else palette.onSurfaceColor().copy(alpha = 0.3f),
                        ),
                )
            }
        }
        ProgressKind.SEGMENTED -> Row(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            repeat(16) { i ->
                Box(
                    Modifier.weight(1f).height(6.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(
                            if (i < 7) palette.primaryColor()
                            else palette.onSurfaceColor().copy(alpha = 0.25f),
                        ),
                )
            }
        }
        ProgressKind.WAVEFORM -> Row(
            Modifier.fillMaxWidth().height(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(28) { i ->
                val v = PreviewBars[i % PreviewBars.size]
                Box(
                    Modifier.width(2.dp).fillMaxHeight(0.25f + 0.75f * v)
                        .clip(RoundedCornerShape(1.dp))
                        .background(
                            if (i < 12) palette.accentColor()
                            else palette.onSurfaceColor().copy(alpha = 0.35f),
                        ),
                )
            }
        }
        else -> {
            val trackH = (spec.progressHeightDp * 0.7f).coerceIn(2.dp, 8.dp)
            Box(
                Modifier.fillMaxWidth().height(trackH)
                    .clip(RoundedCornerShape(50))
                    .background(palette.onSurfaceColor().copy(alpha = 0.25f)),
            ) {
                Box(
                    Modifier.fillMaxWidth(fraction).fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (spec.progressKind == ProgressKind.GRADIENT_GLOW) {
                                Brush.horizontalGradient(
                                    listOf(palette.primaryColor(),
                                        palette.accentColor()),
                                )
                            } else {
                                Brush.horizontalGradient(
                                    listOf(palette.primaryColor(),
                                        palette.primaryColor()),
                                )
                            },
                        ),
                )
            }
        }
    }
    if (spec.showTimeLabels) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("1:24", fontSize = 8.sp, fontFamily = spec.fontFamily(),
                color = palette.onSurfaceColor().copy(alpha = 0.7f))
            Text("3:20", fontSize = 8.sp, fontFamily = spec.fontFamily(),
                color = palette.onSurfaceColor().copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun PreviewControls(spec: PlayerDesignSpec) {
    val palette = spec.palette
    val playSize = (spec.playButtonDp * 0.55f).coerceIn(30.dp, 48.dp)
    val skipSize = (spec.skipButtonDp * 0.5f).coerceIn(22.dp, 32.dp)
    @Composable
    fun RowControls() {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = when (spec.controlsLayout) {
                ControlsLayout.SPREAD_ROW, ControlsLayout.BOTTOM_BAR ->
                    Arrangement.SpaceBetween
                ControlsLayout.COMPACT_LEFT -> Arrangement.spacedBy(6.dp)
                else -> Arrangement.SpaceEvenly
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (spec.showShuffleRepeat) {
                Icon(Icons.Filled.Shuffle, contentDescription = null,
                    tint = palette.onSurfaceColor().copy(alpha = 0.75f),
                    modifier = Modifier.size(14.dp))
            }
            Icon(Icons.Filled.SkipPrevious, contentDescription = null,
                tint = palette.onSurfaceColor(), modifier = Modifier.size(skipSize))
            Box(
                Modifier.size(playSize)
                    .shadow(spec.glowDp * 0.5f, spec.playButtonShape())
                    .clip(spec.playButtonShape())
                    .background(
                        Brush.linearGradient(
                            listOf(palette.primaryColor(), palette.accentColor()),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null,
                    tint = Color.White, modifier = Modifier.size(playSize * 0.6f))
            }
            Icon(Icons.Filled.SkipNext, contentDescription = null,
                tint = palette.onSurfaceColor(), modifier = Modifier.size(skipSize))
            if (spec.showShuffleRepeat) {
                Icon(Icons.Filled.Repeat, contentDescription = null,
                    tint = palette.onSurfaceColor().copy(alpha = 0.75f),
                    modifier = Modifier.size(14.dp))
            }
        }
    }
    when (spec.controlsLayout) {
        ControlsLayout.FLOATING_PILL, ControlsLayout.BOTTOM_BAR -> Box(
            Modifier.fillMaxWidth()
                .clip(
                    if (spec.controlsLayout == ControlsLayout.FLOATING_PILL) {
                        RoundedCornerShape(50)
                    } else {
                        RoundedCornerShape(spec.cardCornerDp)
                    },
                )
                .background(palette.surfaceColor().copy(alpha = spec.panelAlpha + 0.25f))
                .then(
                    if (spec.borderWidthDp > 0.dp) Modifier.border(
                        spec.borderWidthDp, palette.accentColor().copy(alpha = 0.6f),
                        if (spec.controlsLayout == ControlsLayout.FLOATING_PILL) {
                            RoundedCornerShape(50)
                        } else {
                            RoundedCornerShape(spec.cardCornerDp)
                        },
                    ) else Modifier,
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) { RowControls() }
        ControlsLayout.STACKED_HERO -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) { RowControls() }
        else -> RowControls()
    }
}

@Composable
private fun PreviewLyricsStrip(spec: PlayerDesignSpec) {
    val palette = spec.palette
    when (spec.lyricsPanelKind) {
        LyricsPanelKind.HIDDEN_TOGGLE -> Unit
        LyricsPanelKind.TICKER -> Text(
            "♪ línea actual de la letra…", fontSize = 9.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, fontFamily = spec.fontFamily(),
            color = palette.accentColor(),
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(palette.surfaceColor().copy(alpha = spec.panelAlpha))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        LyricsPanelKind.INLINE_TEXT -> Column {
            Text("Línea actual de la letra", fontSize = 11.sp,
                fontWeight = FontWeight.Bold, fontFamily = spec.fontFamily(),
                color = palette.onSurfaceColor(), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text("y la siguiente línea…", fontSize = 9.sp,
                fontFamily = spec.fontFamily(),
                color = palette.onSurfaceColor().copy(alpha = 0.6f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        else -> Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(spec.cardCornerDp * 0.7f))
                .background(palette.surfaceColor().copy(alpha = spec.panelAlpha))
                .then(
                    if (spec.borderWidthDp > 0.dp) Modifier.border(
                        spec.borderWidthDp, palette.primaryColor().copy(alpha = 0.5f),
                        RoundedCornerShape(spec.cardCornerDp * 0.7f),
                    ) else Modifier,
                )
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Text("Línea actual de la letra", fontSize = 11.sp,
                fontWeight = FontWeight.Bold, fontFamily = spec.fontFamily(),
                color = palette.onSurfaceColor(), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text("y la siguiente línea…", fontSize = 9.sp,
                fontFamily = spec.fontFamily(),
                color = palette.onSurfaceColor().copy(alpha = 0.65f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Miniatura de un diseño para la galería: maqueta de teléfono dibujada
 * desde [specFor] con los [prefs] actuales, para que la vista previa
 * respete tamaño de portada/controles y tema propio del usuario.
 * Tocar la tarjeta llama a [onClick] (seleccionar el diseño).
 */
@Composable
fun PlayerDesignPreview(
    design: PlayerDesign,
    prefs: Prefs = Prefs(),
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val spec = remember(design, prefs) { specFor(design, prefs) }
    val palette = spec.palette
    val tokens = LocalDesignTokens.current
    // Material You: la miniatura usa los tokens reales de la app.
    val effectivePalette = if (spec.useMaterialYouPalette) {
        DesignPalette(
            primary = tokens.semantic.primary.toArgb(),
            secondary = tokens.semantic.secondary.toArgb(),
            accent = tokens.semantic.accent.toArgb(),
            background = tokens.semantic.background.toArgb(),
            surface = tokens.semantic.card.toArgb(),
            onSurface = tokens.semantic.text.toArgb(),
        )
    } else palette
    val shown = remember(spec, effectivePalette) { spec.copy(palette = effectivePalette) }
    val cardShape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .clip(cardShape)
            .background(shown.backgroundBrush())
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) effectivePalette.accentColor()
                    else effectivePalette.onSurfaceColor().copy(alpha = 0.25f),
                shape = cardShape,
            )
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(if (spec.coverPosition == CoverPosition.FULL_BLEED) 0.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        val pad = if (spec.coverPosition == CoverPosition.FULL_BLEED) 12.dp else 0.dp
        when (spec.coverPosition) {
            CoverPosition.SMALL_LEFT_ROW -> Row(
                Modifier.fillMaxWidth().padding(horizontal = pad),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PreviewCover(
                    shown,
                    Modifier.fillMaxWidth(spec.coverWidthFraction + 0.08f)
                        .aspectRatio(1f),
                )
                Column(Modifier.weight(1f)) {
                    Text("Título de la canción", fontSize = 13.sp,
                        fontWeight = FontWeight(spec.titleWeight),
                        fontFamily = spec.fontFamily(),
                        color = effectivePalette.onSurfaceColor(), maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    Text("Artista · Álbum", fontSize = 10.sp,
                        fontFamily = spec.fontFamily(),
                        color = effectivePalette.onSurfaceColor().copy(alpha = 0.7f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (spec.showFidelityBadge) {
                        Text("FLAC · 24 bit", fontSize = 8.sp,
                            color = effectivePalette.accentColor())
                    }
                }
            }
            else -> {
                Box(
                    Modifier.fillMaxWidth(),
                    contentAlignment = when (spec.coverPosition) {
                        CoverPosition.LEFT_TOP -> Alignment.CenterStart
                        else -> Alignment.Center
                    },
                ) {
                    PreviewCover(
                        shown,
                        Modifier.fillMaxWidth(spec.coverWidthFraction)
                            .aspectRatio(1f / spec.coverAspectRatio.coerceIn(0.6f, 1.4f)),
                    )
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = pad),
                    horizontalAlignment = when (spec.titleAlign) {
                        TextAlign.Start -> Alignment.Start
                        TextAlign.End -> Alignment.End
                        else -> Alignment.CenterHorizontally
                    },
                ) {
                    Text("Título de la canción",
                        fontSize = (spec.titleSizeSp * 0.58f).sp,
                        fontWeight = FontWeight(spec.titleWeight),
                        fontFamily = spec.fontFamily(),
                        textAlign = spec.titleAlign,
                        color = effectivePalette.onSurfaceColor(), maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text("Artista · Álbum",
                        fontSize = (spec.artistSizeSp * 0.72f).sp,
                        fontFamily = spec.fontFamily(),
                        textAlign = spec.titleAlign,
                        color = effectivePalette.onSurfaceColor().copy(alpha = 0.7f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (spec.showFidelityBadge) {
                        Text("FLAC · 24 bit / 96 kHz", fontSize = 8.sp,
                            color = effectivePalette.accentColor(),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(1.dp,
                                    effectivePalette.accentColor().copy(alpha = 0.6f),
                                    RoundedCornerShape(50))
                                .padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = pad),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            PreviewLyricsStrip(shown)
            PreviewVisualizer(shown)
            PreviewProgress(shown)
            PreviewControls(shown)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    design.label, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = effectivePalette.onSurfaceColor(), maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Text("Activo", fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(effectivePalette.accentColor())
                            .padding(horizontal = 7.dp, vertical = 2.dp))
                }
            }
            Text(
                design.description, fontSize = 9.sp, lineHeight = 12.sp,
                color = effectivePalette.onSurfaceColor().copy(alpha = 0.75f),
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(1.dp))
    }
}

/**
 * Galería completa de diseños en dos columnas. No usa LazyGrid a propósito:
 * el Centro de personalización ya vive en un Column con verticalScroll y
 * anidar una lista perezosa ahí rompe la medición.
 */
@Composable
fun PlayerDesignGallery(
    selected: PlayerDesign,
    prefs: Prefs = Prefs(),
    onSelect: (PlayerDesign) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PlayerDesign.entries.chunked(2).forEach { rowDesigns ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                rowDesigns.forEach { design ->
                    PlayerDesignPreview(
                        design = design,
                        prefs = prefs,
                        selected = design == selected,
                        onClick = { onSelect(design) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowDesigns.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * Sección lista para insertar en la categoría "Reproductor" de
 * CustomizationSections: título, explicación y galería. El llamador decide
 * cómo persistir la elección (ver pref nueva `playerDesign` en el resumen
 * de integración).
 */
@Composable
fun PlayerDesignGallerySection(
    selected: PlayerDesign,
    prefs: Prefs = Prefs(),
    onSelect: (PlayerDesign) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Diseño del reproductor",
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(
            "Cambia la composición completa (portada, controles, progreso, " +
                "letras y fondo), no solo los colores. Por defecto: " +
                "Glassmorphism · Neón, la Identidad C.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText,
        )
        PlayerDesignGallery(selected = selected, prefs = prefs, onSelect = onSelect)
    }
}
