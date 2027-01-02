@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.autolyrics.web

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Etapa 6 (evolución 2) — Galería de visualizadores con datos reales.
 *
 * Fuente única de datos: [AudioLevels] (Dsp.kt), alimentado en el hilo de
 * audio con el PCM que realmente va a sonar: 24 bandas FFT logarítmicas
 * 40 Hz–16 kHz normalizadas 0..1 en escala dB (-60..0 dBFS), pico y RMS.
 * Ningún estilo inventa movimiento: sin señal (pausa o niveles obsoletos)
 * todo decae a cero y el bucle de lectura se detiene.
 *
 * Honestidad sobre onda y osciloscopio: [AudioLevels] NO expone la forma
 * de onda temporal (el anillo PCM es privado del hilo de audio). Esos dos
 * estilos se DERIVAN de las bandas reales: la onda es el perfil espectral
 * espejado escalado por el RMS real, y el osciloscopio es una
 * reconstrucción determinista (suma de senos ponderada por la magnitud de
 * cada banda; la FFT actual no conserva la fase, así que no es el PCM
 * original). Si algún día se expone el PCM, basta sustituir esos dos
 * dibujos; el resto ya usa datos directos.
 *
 * Rendimiento / no interferir con la reproducción:
 * - Nada corre en el hilo de audio; aquí solo se leen los @Volatile.
 * - Lectura limitada a ~30 fps y solo mientras suena o queda caída por
 *   animar; en pausa y ya en cero, el efecto termina (0 trabajo).
 * - El estado de fotograma se lee dentro del lambda de dibujo del Canvas,
 *   así que cada fotograma invalida solo la fase de dibujo, sin
 *   recomponer el árbol ni al padre.
 * - Arrays reutilizados (sin asignaciones por fotograma salvo Path/Brush
 *   del propio dibujo, inevitables en Canvas).
 */

/** Estilos de la galería. El ordinal es el valor pensado para prefs. */
enum class VisualizerStyle(val labelEs: String) {
    SPECTRUM_FFT("Espectro FFT"),
    BARS("Barras"),
    WAVE("Onda"),
    CIRCULAR("Circular"),
    VU_METER("VU meter"),
    OSCILLOSCOPE("Osciloscopio"),
    PARTICLES("Partículas"),
    MINIMAL("Minimalista"),
    RETRO("Retro");

    companion object {
        fun fromOrdinalOrDefault(ordinal: Int): VisualizerStyle =
            entries.getOrElse(ordinal) { BARS }
    }
}

/**
 * Parámetros de personalización (espejo de las prefs futuras; ver resumen
 * de integración). Todos los rangos se recortan al usarlos.
 *
 * @param sensitivity ganancia sobre las bandas/picos: 0.2..3 (1 = real).
 * @param barCount barras/columnas donde aplica: 4..64 (se remuestrean las
 *   24 bandas reales por interpolación; más barras no inventa detalle).
 * @param heightDp alto base en dp antes de [sizeScale].
 * @param sizeScale tamaño: 0.4..2.5.
 * @param alpha transparencia global: 0..1.
 * @param intensity brillo/grosor/tamaño de partícula: 0..2 (1 = normal).
 * @param fallSpeed velocidad de caída de barras y picos: 0..1.
 * @param smoothing suavizado de subida: 0 = directo, 1 = muy suave.
 * @param accentArgb color principal ARGB; null = primario del tema.
 * @param secondaryArgb color secundario ARGB; null = terciario del tema.
 * @param showPeakCaps tapas de pico en barras/retro.
 */
data class VisualizerConfig(
    val sensitivity: Float = 1.0f,
    val barCount: Int = 24,
    val heightDp: Int = 96,
    val sizeScale: Float = 1.0f,
    val alpha: Float = 1.0f,
    val intensity: Float = 1.0f,
    val fallSpeed: Float = 0.45f,
    val smoothing: Float = 0.35f,
    val accentArgb: Int? = null,
    val secondaryArgb: Int? = null,
    val showPeakCaps: Boolean = true,
) {
    internal fun coerced(): VisualizerConfig = copy(
        sensitivity = sensitivity.coerceIn(0.2f, 3.0f),
        barCount = barCount.coerceIn(4, 64),
        heightDp = heightDp.coerceIn(24, 480),
        sizeScale = sizeScale.coerceIn(0.4f, 2.5f),
        alpha = alpha.coerceIn(0f, 1f),
        intensity = intensity.coerceIn(0f, 2f),
        fallSpeed = fallSpeed.coerceIn(0f, 1f),
        smoothing = smoothing.coerceIn(0f, 1f),
    )
}

/**
 * Config desde las prefs que YA existen (acento del tema propio o color
 * personalizado; si no, colores del tema Material). Cuando se añadan las
 * prefs de visualizador, este es el único punto a ampliar.
 */
fun visualizerConfigFromPrefs(prefs: Prefs): VisualizerConfig = VisualizerConfig(
    sensitivity = prefs.visualizerSensitivity,
    barCount = prefs.visualizerBarCount,
    heightDp = prefs.visualizerHeightDp,
    sizeScale = prefs.visualizerSizeScale,
    alpha = prefs.visualizerAlpha,
    intensity = prefs.visualizerIntensity,
    fallSpeed = prefs.visualizerFallSpeed,
    smoothing = prefs.visualizerSmoothing,
    accentArgb = when {
        !prefs.visualizerUseThemeColor -> prefs.visualizerColorArgb
        prefs.useCustomTheme -> prefs.themeAccent
        prefs.customColorEnabled -> prefs.customColorArgb
        else -> null
    },
    secondaryArgb = if (prefs.useCustomTheme) prefs.themeBar else null,
    showPeakCaps = prefs.visualizerShowPeakCaps,
)

/** Selector de estilo (chips) para la pantalla de personalización. */
@Composable
fun VisualizerStylePicker(
    selected: VisualizerStyle,
    onSelect: (VisualizerStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        VisualizerStyle.entries.forEach { style ->
            FilterChip(
                selected = style == selected,
                onClick = { onSelect(style) },
                label = { Text(style.labelEs) },
            )
        }
    }
}

/**
 * Visualizador elegido, alimentado por [AudioLevels] a ~30 fps.
 * En pausa decae a cero y deja de trabajar; no anima nada por su cuenta.
 * El alto sale de [VisualizerConfig]; un `Modifier.height(...)` del
 * llamador manda sobre él. La posición es asunto del layout padre.
 */
@Composable
fun VisualizerGalleryView(
    style: VisualizerStyle,
    config: VisualizerConfig = VisualizerConfig(),
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val cfg = remember(config) { config.coerced() }
    val engine = remember { VizEngine() }
    val tick = remember { mutableIntStateOf(0) }
    val textMeasurer = rememberTextMeasurer()

    val tokens = LocalDesignTokens.current
    val colors = remember(cfg, tokens) {
        VizColors(
            accent = cfg.accentArgb?.let { Color(it) } ?: tokens.semantic.accent,
            secondary = cfg.secondaryArgb?.let { Color(it) } ?: tokens.semantic.secondary,
            track = tokens.semantic.card,
            onSurface = tokens.semantic.text,
        )
    }

    LaunchedEffect(isPlaying, style, cfg) {
        var lastMs = System.currentTimeMillis()
        while (true) {
            val now = System.currentTimeMillis()
            val dtSec = ((now - lastMs) / 1000f).coerceIn(0.001f, 0.1f)
            lastMs = now
            // Niveles obsoletos = no está sonando audio real (pausa, fin
            // de pista, DSP sin buffers): se trata como silencio.
            val stale = now - AudioLevels.updatedAtMs > 600
            val active = isPlaying && !stale
            engine.step(
                targetBands = if (active) AudioLevels.bands else null,
                targetPeak = if (active) AudioLevels.peak else 0f,
                targetRms = if (active) AudioLevels.rms else 0f,
                cfg = cfg,
                dtSec = dtSec,
                particles = style == VisualizerStyle.PARTICLES,
                oscilloscope = style == VisualizerStyle.OSCILLOSCOPE,
            )
            tick.intValue++
            when {
                active || !engine.settled -> delay(33) // ~30 fps
                isPlaying -> delay(250) // sonando pero sin niveles: vigilar barato
                else -> break // pausa y en cero: cero trabajo hasta reanudar
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height((cfg.heightDp * cfg.sizeScale).dp),
    ) {
        // Leer el tick aquí (fase de dibujo) evita recomposiciones.
        @Suppress("UNUSED_EXPRESSION") tick.intValue
        when (style) {
            VisualizerStyle.SPECTRUM_FFT -> drawSpectrum(engine, cfg, colors)
            VisualizerStyle.BARS -> drawBars(engine, cfg, colors)
            VisualizerStyle.WAVE -> drawWave(engine, cfg, colors)
            VisualizerStyle.CIRCULAR -> drawCircular(engine, cfg, colors)
            VisualizerStyle.VU_METER -> drawVuMeter(engine, cfg, colors, textMeasurer)
            VisualizerStyle.OSCILLOSCOPE -> drawOscilloscope(engine, cfg, colors)
            VisualizerStyle.PARTICLES -> drawParticles(engine, cfg, colors)
            VisualizerStyle.MINIMAL -> drawMinimal(engine, cfg, colors)
            VisualizerStyle.RETRO -> drawRetro(engine, cfg, colors)
        }
    }
}

// ── Motor de fotograma (sin asignaciones por frame) ─────────────────────────

private class VizColors(
    val accent: Color,
    val secondary: Color,
    val track: Color,
    val onSurface: Color,
)

private class VizEngine {
    val bands = FloatArray(24)      // bandas suavizadas 0..1 (con sensibilidad)
    val peakCaps = FloatArray(24)   // tapas de pico por banda
    val scratch = FloatArray(64)    // remuestreo a barCount
    var peak = 0f                   // pico lineal suavizado (con sensibilidad)
    var rms = 0f
    var vuPeakHoldDb = -60f
    var phase = 0.0                 // solo osciloscopio derivado
    var settled = true
        private set

    // Partículas: pool fijo, posiciones semilla deterministas (la semilla
    // solo coloca; el movimiento sale de la energía real de su banda).
    val pX = FloatArray(PARTICLES)
    val pY = FloatArray(PARTICLES)
    val pVx = FloatArray(PARTICLES)
    val pVy = FloatArray(PARTICLES)
    val pLife = FloatArray(PARTICLES)

    init {
        val rnd = Random(42)
        for (i in 0 until PARTICLES) {
            pX[i] = rnd.nextFloat()
            pY[i] = rnd.nextFloat()
            pLife[i] = rnd.nextFloat()
        }
    }

    fun step(
        targetBands: FloatArray?,
        targetPeak: Float,
        targetRms: Float,
        cfg: VisualizerConfig,
        dtSec: Float,
        particles: Boolean,
        oscilloscope: Boolean,
    ) {
        val attack = 1f - cfg.smoothing * 0.85f
        // Caída en unidades de escala completa por segundo (30 fps aprox).
        val fallPerSec = 0.12f + cfg.fallSpeed * 2.7f
        val fall = fallPerSec * dtSec
        var maxBand = 0f
        for (i in bands.indices) {
            val raw = targetBands?.getOrElse(i) { 0f } ?: 0f
            val target = (raw * cfg.sensitivity).coerceIn(0f, 1f)
            bands[i] = if (target >= bands[i]) {
                bands[i] + (target - bands[i]) * attack
            } else {
                max(target, bands[i] - fall)
            }
            if (bands[i] >= peakCaps[i]) peakCaps[i] = bands[i]
            else peakCaps[i] = max(bands[i], peakCaps[i] - fall * 0.35f)
            if (bands[i] > maxBand) maxBand = bands[i]
        }
        val peakTarget = (targetPeak * cfg.sensitivity).coerceIn(0f, 1.5f)
        peak = if (peakTarget >= peak) peak + (peakTarget - peak) * attack
        else max(peakTarget, peak - fall)
        val rmsTarget = (targetRms * cfg.sensitivity).coerceIn(0f, 1.5f)
        rms = if (rmsTarget >= rms) rms + (rmsTarget - rms) * attack
        else max(rmsTarget, rms - fall * 0.7f)

        val peakDb = dbOf(peak)
        vuPeakHoldDb = max(peakDb, vuPeakHoldDb - (4f + cfg.fallSpeed * 26f) * dtSec)

        if (oscilloscope && maxBand > 0.01f) {
            // La fase solo avanza con señal real; en silencio, línea plana.
            val bass = (bands[0] + bands[1] + bands[2]) / 3f
            phase += dtSec * 2.0 * PI * (0.6 + bass * 1.4)
        }
        if (particles) stepParticles(cfg, dtSec)
        settled = maxBand < 0.002f && peak < 0.002f &&
            (!particles || pLife.all { it <= 0.01f })
    }

    private fun stepParticles(cfg: VisualizerConfig, dtSec: Float) {
        for (i in 0 until PARTICLES) {
            val e = bands[i % bands.size]
            if (e > 0.03f) {
                // Empuje hacia arriba proporcional a la energía de su banda
                // y deriva hacia fuera desde el centro con los graves.
                pVy[i] -= e * (0.55f + 0.45f * cfg.intensity) * dtSec
                pVx[i] += (pX[i] - 0.5f) * bands[1] * 0.35f * dtSec
                pLife[i] = min(1f, pLife[i] + e * dtSec * 3f)
            } else {
                pLife[i] = max(0f, pLife[i] - dtSec * 0.8f)
            }
            pVy[i] *= 0.94f
            pVx[i] *= 0.96f
            pX[i] += pVx[i] * dtSec
            pY[i] += pVy[i] * dtSec
            if (pY[i] < -0.05f || pX[i] < -0.05f || pX[i] > 1.05f) {
                // Renace abajo solo si su banda tiene energía real; si no,
                // espera invisible (nada se mueve en silencio).
                val band = i % bands.size
                pX[i] = (band + 0.5f) / bands.size +
                    ((i * 37 % 13) - 6) * 0.004f
                pY[i] = 1.02f
                pVx[i] = 0f
                pVy[i] = 0f
                pLife[i] = if (bands[band] > 0.03f) 0.6f else 0f
            }
        }
    }

    /** Remuestrea las 24 bandas a [count] valores en [scratch]. */
    fun resample(count: Int): FloatArray {
        if (count == bands.size) {
            bands.copyInto(scratch)
            return scratch
        }
        for (i in 0 until count) {
            val pos = i.toFloat() / (count - 1) * (bands.size - 1)
            val lo = pos.toInt().coerceIn(0, bands.size - 2)
            val frac = pos - lo
            scratch[i] = bands[lo] * (1f - frac) + bands[lo + 1] * frac
        }
        return scratch
    }

    fun resamplePeaks(count: Int): FloatArray {
        // Tapas desde las bandas ya remuestreadas en scratch no sirve (se
        // pisan); se calculan aparte en un segundo array perezoso.
        val out = peakScratch
        if (count == peakCaps.size) {
            peakCaps.copyInto(out)
            return out
        }
        for (i in 0 until count) {
            val pos = i.toFloat() / (count - 1) * (peakCaps.size - 1)
            val lo = pos.toInt().coerceIn(0, peakCaps.size - 2)
            val frac = pos - lo
            out[i] = peakCaps[lo] * (1f - frac) + peakCaps[lo + 1] * frac
        }
        return out
    }

    private val peakScratch = FloatArray(64)

    companion object {
        const val PARTICLES = 96
    }
}

private fun dbOf(linear: Float): Float =
    if (linear > 0.001f) (20.0 * log10(linear.toDouble())).toFloat() else -60f

/** dBFS -60..0 → 0..1 (misma escala que las bandas de AudioLevels). */
private fun dbNorm(linear: Float): Float = ((dbOf(linear) + 60f) / 60f).coerceIn(0f, 1f)

private fun Color.a(alpha: Float): Color = copy(alpha = (this.alpha * alpha).coerceIn(0f, 1f))

// ── Estilos ──────────────────────────────────────────────────────────────────

private fun DrawScope.drawSpectrum(e: VizEngine, cfg: VisualizerConfig, c: VizColors) {
    val count = cfg.barCount
    val v = e.resample(count)
    val w = size.width
    val h = size.height
    val path = Path()
    val stepX = w / (count - 1)
    path.moveTo(0f, h - v[0] * h)
    for (i in 1 until count) {
        val x = i * stepX
        val y = h - v[i] * h
        val prevX = (i - 1) * stepX
        val prevY = h - v[i - 1] * h
        path.quadraticTo(prevX, prevY, (prevX + x) / 2f, (prevY + y) / 2f)
    }
    path.lineTo(w, h - v[count - 1] * h)
    val fill = Path().apply {
        addPath(path); lineTo(w, h); lineTo(0f, h); close()
    }
    drawPath(
        fill,
        brush = Brush.verticalGradient(
            listOf(c.accent.a(0.55f * cfg.alpha), c.secondary.a(0.03f * cfg.alpha)),
        ),
    )
    if (cfg.intensity > 0.05f) {
        drawPath(
            path,
            color = c.accent.a(0.18f * cfg.intensity * cfg.alpha),
            style = Stroke(width = 7f * cfg.intensity, cap = StrokeCap.Round),
        )
    }
    drawPath(
        path,
        brush = Brush.horizontalGradient(
            listOf(c.secondary.a(cfg.alpha), c.accent.a(cfg.alpha)),
        ),
        style = Stroke(width = 1.5f + 1.5f * cfg.intensity, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawBars(e: VizEngine, cfg: VisualizerConfig, c: VizColors) {
    val count = cfg.barCount
    val v = e.resample(count)
    val caps = if (cfg.showPeakCaps) e.resamplePeaks(count) else null
    val slot = size.width / count
    val barWidth = slot * (0.45f + 0.25f * min(cfg.intensity, 1.5f) / 1.5f)
    val brush = Brush.verticalGradient(
        listOf(c.accent.a(cfg.alpha), c.secondary.a(cfg.alpha)),
    )
    for (i in 0 until count) {
        val h = max(2f, v[i] * size.height)
        val x = i * slot + (slot - barWidth) / 2f
        drawRoundRect(
            brush = brush,
            topLeft = Offset(x, size.height - h),
            size = Size(barWidth, h),
            cornerRadius = CornerRadius(barWidth / 3f, barWidth / 3f),
        )
        if (caps != null && caps[i] > 0.01f) {
            val capY = size.height - caps[i] * size.height
            drawLine(
                color = c.onSurface.a(0.85f * cfg.alpha),
                start = Offset(x, capY),
                end = Offset(x + barWidth, capY),
                strokeWidth = 2f,
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Onda DERIVADA (AudioLevels no expone PCM temporal): perfil de bandas
 * reales espejado sobre el eje, escalado por el RMS real.
 */
private fun DrawScope.drawWave(e: VizEngine, cfg: VisualizerConfig, c: VizColors) {
    val count = max(cfg.barCount, 32)
    val v = e.resample(min(count, 64))
    val n = min(count, 64)
    val w = size.width
    val midY = size.height / 2f
    val loudness = 0.3f + 0.7f * dbNorm(e.rms)
    val amp = midY * 0.92f * loudness
    val path = Path()
    for (i in 0 until n) {
        val x = i.toFloat() / (n - 1) * w
        val y = midY - v[i] * amp
        if (i == 0) path.moveTo(x, y) else {
            val prevX = (i - 1).toFloat() / (n - 1) * w
            val prevY = midY - v[i - 1] * amp
            path.quadraticTo(prevX, prevY, (prevX + x) / 2f, (prevY + y) / 2f)
        }
    }
    path.lineTo(w, midY - v[n - 1] * amp)
    for (i in n - 1 downTo 0) {
        val x = i.toFloat() / (n - 1) * w
        path.lineTo(x, midY + v[i] * amp)
    }
    path.close()
    drawPath(
        path,
        brush = Brush.verticalGradient(
            listOf(
                c.secondary.a(0.25f * cfg.alpha),
                c.accent.a((0.35f + 0.3f * cfg.intensity) * cfg.alpha),
                c.secondary.a(0.25f * cfg.alpha),
            ),
        ),
    )
    drawLine(
        color = c.onSurface.a(0.25f * cfg.alpha),
        start = Offset(0f, midY),
        end = Offset(w, midY),
        strokeWidth = 1f,
    )
}

private fun DrawScope.drawCircular(e: VizEngine, cfg: VisualizerConfig, c: VizColors) {
    val count = cfg.barCount
    val v = e.resample(count)
    val center = Offset(size.width / 2f, size.height / 2f)
    val minDim = min(size.width, size.height)
    val innerR = minDim * 0.30f
    val maxLen = minDim * 0.19f * (0.6f + 0.4f * cfg.intensity)
    val stroke = max(2f, (2f * PI * innerR / count * 0.55f).toFloat())
    for (i in 0 until count) {
        val angle = -PI / 2 + i.toDouble() / count * 2.0 * PI
        val dirX = cos(angle).toFloat()
        val dirY = sin(angle).toFloat()
        val len = max(2f, v[i] * maxLen)
        val color = lerp(c.secondary, c.accent, i.toFloat() / count)
        drawLine(
            color = color.a(cfg.alpha),
            start = Offset(center.x + dirX * innerR, center.y + dirY * innerR),
            end = Offset(
                center.x + dirX * (innerR + len),
                center.y + dirY * (innerR + len),
            ),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
    // Núcleo: radio según RMS real.
    val coreR = innerR * 0.62f * (0.8f + 0.35f * dbNorm(e.rms))
    drawCircle(
        brush = Brush.radialGradient(
            listOf(c.accent.a(0.85f * cfg.alpha), c.secondary.a(0.25f * cfg.alpha)),
            center = center,
            radius = max(coreR, 1f),
        ),
        radius = coreR,
        center = center,
    )
}

/** VU de un canal (AudioLevels mezcla a mono): pico segmentado en dBFS,
 *  marcador de RMS y retención de pico. Verde→ámbar→rojo es semántica de
 *  nivel; el tramo seguro usa el acento del tema. */
private fun DrawScope.drawVuMeter(
    e: VizEngine,
    cfg: VisualizerConfig,
    c: VizColors,
    textMeasurer: TextMeasurer,
) {
    val w = size.width
    val meterH = min(size.height * 0.55f, 44f)
    val top = (size.height - meterH) / 2f - 8f
    val segments = 28
    val gap = 2f
    val segW = (w - gap * (segments - 1)) / segments
    val vu = dbNorm(e.peak)
    val lit = vu * segments
    val amber = Color(0xFFFFB300)
    val red = Color(0xFFE53935)
    for (i in 0 until segments) {
        val frac = i.toFloat() / segments
        val base = when {
            frac > 0.92f -> red
            frac > 0.75f -> amber
            else -> c.accent
        }
        val on = i < lit
        drawRoundRect(
            color = if (on) base.a(cfg.alpha) else c.track.a(0.55f * cfg.alpha),
            topLeft = Offset(i * (segW + gap), top),
            size = Size(segW, meterH),
            cornerRadius = CornerRadius(2f, 2f),
        )
    }
    // Retención de pico.
    val holdX = ((e.vuPeakHoldDb + 60f) / 60f).coerceIn(0f, 1f) * w
    if (e.vuPeakHoldDb > -59f) {
        drawLine(
            color = c.onSurface.a(0.9f * cfg.alpha),
            start = Offset(holdX, top - 4f),
            end = Offset(holdX, top + meterH + 4f),
            strokeWidth = 2f,
        )
    }
    // Marcador RMS bajo la barra.
    val rmsX = dbNorm(e.rms) * w
    drawLine(
        color = c.secondary.a(cfg.alpha),
        start = Offset(rmsX, top + meterH + 6f),
        end = Offset(rmsX, top + meterH + 12f),
        strokeWidth = 3f,
        cap = StrokeCap.Round,
    )
    // Escala dBFS.
    val labelStyle = TextStyle(
        color = c.onSurface.a(0.65f * cfg.alpha),
        fontSize = 9.sp,
    )
    for (db in intArrayOf(-60, -40, -20, -10, -3, 0)) {
        val text = db.toString()
        val layout = textMeasurer.measure(text, labelStyle)
        val x = ((db + 60f) / 60f * w - layout.size.width / 2f)
            .coerceIn(0f, w - layout.size.width)
        drawText(
            textMeasurer = textMeasurer,
            text = text,
            topLeft = Offset(x, top + meterH + 14f),
            style = labelStyle,
        )
    }
}

/**
 * Osciloscopio DERIVADO (sin PCM temporal ni fase en AudioLevels): suma
 * determinista de senos ponderada por la magnitud real de cada banda.
 * En silencio es una línea plana; nunca oscila por su cuenta.
 */
private fun DrawScope.drawOscilloscope(e: VizEngine, cfg: VisualizerConfig, c: VizColors) {
    val w = size.width
    val h = size.height
    val midY = h / 2f
    val grid = c.onSurface.a(0.12f * cfg.alpha)
    for (i in 1..3) {
        val y = h * i / 4f
        drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
    }
    for (i in 1..7) {
        val x = w * i / 8f
        drawLine(grid, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
    }
    var sum = 0f
    for (b in e.bands) sum += b
    val points = 160
    val path = Path()
    for (p in 0 until points) {
        val u = p.toFloat() / (points - 1)
        var y = 0.0
        if (sum > 0.01f) {
            for (k in e.bands.indices) {
                val cycles = 1.0 + k * 0.55 // graves a la izquierda, agudos densos
                y += e.bands[k] * sin(2.0 * PI * cycles * u + e.phase + k * 1.7)
            }
            y /= max(sum.toDouble(), 1.2)
        }
        val px = u * w
        val py = midY - (y * midY * 0.88 * (0.5 + 0.5 * cfg.intensity)).toFloat()
        if (p == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    if (cfg.intensity > 0.05f && sum > 0.01f) {
        drawPath(
            path,
            color = c.accent.a(0.16f * cfg.intensity * cfg.alpha),
            style = Stroke(width = 6f * cfg.intensity, cap = StrokeCap.Round),
        )
    }
    drawPath(
        path,
        color = c.accent.a(cfg.alpha),
        style = Stroke(width = 1.5f + cfg.intensity, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawParticles(e: VizEngine, cfg: VisualizerConfig, c: VizColors) {
    val w = size.width
    val h = size.height
    val baseR = max(1.5f, h / 60f)
    for (i in 0 until VizEngine.PARTICLES) {
        val life = e.pLife[i]
        if (life <= 0.01f) continue
        val energy = e.bands[i % e.bands.size]
        val color = lerp(c.secondary, c.accent, (i % e.bands.size) / 23f)
        val radius = baseR * (0.6f + energy * 1.8f * cfg.intensity)
        drawCircle(
            color = color.a((0.15f + 0.85f * energy) * life * cfg.alpha),
            radius = radius,
            center = Offset(e.pX[i] * w, e.pY[i] * h),
        )
    }
}

private fun DrawScope.drawMinimal(e: VizEngine, cfg: VisualizerConfig, c: VizColors) {
    val count = cfg.barCount
    val v = e.resample(count)
    val w = size.width
    val midY = size.height / 2f
    val amp = size.height * 0.36f
    drawLine(
        color = c.track.a(0.8f * cfg.alpha),
        start = Offset(0f, midY),
        end = Offset(w, midY),
        strokeWidth = 1f,
    )
    val path = Path()
    for (i in 0 until count) {
        val x = if (count == 1) w / 2f else i.toFloat() / (count - 1) * w
        val y = midY - v[i] * amp
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(
        path,
        color = c.accent.a(0.55f * cfg.alpha),
        style = Stroke(width = 1.5f, cap = StrokeCap.Round),
    )
    for (i in 0 until count) {
        val x = if (count == 1) w / 2f else i.toFloat() / (count - 1) * w
        drawCircle(
            color = c.accent.a(cfg.alpha),
            radius = 1.5f + v[i] * 2.5f * cfg.intensity,
            center = Offset(x, midY - v[i] * amp),
        )
    }
}

/** Retro: columnas LED segmentadas cuantizadas, con tapa de pico. */
private fun DrawScope.drawRetro(e: VizEngine, cfg: VisualizerConfig, c: VizColors) {
    val count = min(cfg.barCount, 32)
    val v = e.resample(count)
    val caps = if (cfg.showPeakCaps) e.resamplePeaks(count) else null
    val rows = 12
    val slotW = size.width / count
    val slotH = size.height / rows
    val blockW = slotW * 0.72f
    val blockH = slotH * 0.68f
    val red = Color(0xFFE53935)
    val amber = Color(0xFFFFB300)
    for (i in 0 until count) {
        val litRows = (v[i] * rows + 0.5f).toInt().coerceIn(0, rows)
        val capRow = caps?.let { (it[i] * rows + 0.5f).toInt().coerceIn(0, rows) } ?: 0
        val x = i * slotW + (slotW - blockW) / 2f
        for (r in 0 until rows) {
            val frac = r.toFloat() / rows
            val base = when {
                frac > 0.85f -> red
                frac > 0.65f -> amber
                else -> lerp(c.secondary, c.accent, frac / 0.65f)
            }
            val isCap = cfg.showPeakCaps && r == capRow - 1 && capRow > litRows
            val on = r < litRows || isCap
            val y = size.height - (r + 1) * slotH + (slotH - blockH) / 2f
            drawRect(
                color = if (on) base.a(cfg.alpha) else c.track.a(0.35f * cfg.alpha),
                topLeft = Offset(x, y),
                size = Size(blockW, blockH),
            )
        }
    }
}
