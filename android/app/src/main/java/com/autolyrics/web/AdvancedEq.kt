package com.autolyrics.web

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * Etapa 5 (evolución 2) — Ecualizador y efectos avanzados: presets
 * editables e ilimitados.
 *
 * Módulo autocontenido: no modifica [Prefs], [EqPresets] ni
 * [AudioProfile]. Los presets del usuario se guardan como JSON en un
 * SharedPreferences propio ("advanced_eq_presets_v1"), sin tope
 * artificial de cantidad. Los de fábrica viven en código
 * ([AdvancedEqFactoryPresets]) y no se persisten: para cambiar uno se
 * duplica y se edita la copia.
 *
 * Un preset guarda la foto completa del sonido: bandas del EQ (en
 * milibeles), modo gráfico/paramétrico con sus puntos, efectos del
 * sistema (bass boost, virtualizer, loudness) y todo el DSP propio
 * (preamp, graves/agudos shelf, balance, ancho estéreo, crossfeed,
 * compresor, limitador, normalización, FIR y ReplayGain). Esto cubre
 * también FIR y ReplayGain, que [AudioProfile] no guarda.
 *
 * Integración en el diálogo EQ de PlayerScreen (`EqualizerDialog`),
 * sustituyendo el bloque `Text("Presets")` + FlowRow de [EqPresets]
 * (o justo antes de él, si se quieren conservar los chips viejos):
 *
 * ```
 * AdvancedEqPresetGallery(
 *     currentPrefs = prefs,
 *     bandCount = bands.size,
 *     onApply = { preset, bandsMb ->
 *         update(prefs.withAdvancedEqPreset(preset, bandsMb))
 *     },
 * )
 * ```
 *
 * `update(...)` ya hace `onChange(new)` + `AudioFx.apply(new)` dentro
 * del diálogo, así que aplicar un preset suena y se persiste igual que
 * mover un slider. La galería no toca Prefs por su cuenta: todo sale
 * por el callback `onApply` con el preset y las bandas ya interpoladas
 * al número de bandas del dispositivo.
 */

/** Frecuencias canónicas (Hz) de las bandas de fábrica / de 5 bandas. */
val AdvancedEqCanonicalFreqsHz: List<Int> = listOf(60, 230, 910, 3600, 14000)

/**
 * Un preset de ecualizador + DSP. Las bandas van en milibeles
 * (100 mB = 1 dB) y pueden ser 5 (canónicas) o las que tuviera el
 * dispositivo al guardar; al aplicar se interpolan con [bandsFor].
 */
data class AdvancedEqPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val isFactory: Boolean = false,
    val bandsMb: List<Int> = List(AdvancedEqCanonicalFreqsHz.size) { 0 },
    val eqEnabled: Boolean = true,
    val eqParametric: Boolean = false,
    val parametricBands: String = "60,0,10;230,0,10;910,0,10;3600,0,10;14000,0,10",
    // Efectos del sistema Android (solo suenan con el DSP propio apagado).
    val bassBoost: Int = 0, // 0..1000
    val virtualizer: Int = 0, // 0..1000
    val loudnessMb: Int = 0, // -1000..1500
    // Motor DSP propio (C++).
    val dspEnabled: Boolean = true,
    val dspPreampMb: Int = 0, // -1500..1500
    val dspBassMb: Int = 0, // -1200..1200
    val dspTrebleMb: Int = 0, // -1200..1200
    val dspBalance: Int = 0, // -100..100
    val dspWidth: Int = 100, // 0..200, 100 = normal
    val dspCrossfeed: Int = 0, // 0..100
    val dspCompressor: Int = 0, // 0..100
    val dspLimiter: Boolean = true,
    val dspNormalize: Boolean = false,
    val dspFirEnabled: Boolean = false,
    val dspFirCutoffKhz: Int = 16, // 8..20
    val replayGainMode: Int = 0, // 0 apagado, 1 por canción, 2 por álbum
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    /**
     * Bandas listas para un dispositivo con [bandCount] bandas: exactas
     * si coincide el número, interpoladas linealmente si no (mismo
     * criterio que [presetForBands]).
     */
    fun bandsFor(bandCount: Int): List<Int> {
        if (bandCount <= 0) return emptyList()
        if (bandsMb.isEmpty()) return List(bandCount) { 0 }
        if (bandsMb.size == bandCount) {
            return bandsMb.map { it.coerceIn(-1500, 1500) }
        }
        if (bandCount == 1) return listOf(bandsMb.first().coerceIn(-1500, 1500))
        return List(bandCount) { i ->
            val pos = i.toFloat() / (bandCount - 1) * (bandsMb.size - 1)
            val low = pos.toInt().coerceIn(0, bandsMb.lastIndex)
            val high = (low + 1).coerceAtMost(bandsMb.lastIndex)
            val frac = pos - low
            (bandsMb[low] * (1 - frac) + bandsMb[high] * frac)
                .toInt().coerceIn(-1500, 1500)
        }
    }

    /** Copia con todos los valores dentro de los rangos de [Prefs]. */
    fun sanitized(): AdvancedEqPreset = copy(
        name = name.trim().ifEmpty { "Mi preset" },
        bandsMb = bandsMb.map { it.coerceIn(-1500, 1500) },
        parametricBands = parametricBands.ifBlank {
            "60,0,10;230,0,10;910,0,10;3600,0,10;14000,0,10"
        },
        bassBoost = bassBoost.coerceIn(0, 1000),
        virtualizer = virtualizer.coerceIn(0, 1000),
        loudnessMb = loudnessMb.coerceIn(-1000, 1500),
        dspPreampMb = dspPreampMb.coerceIn(-1500, 1500),
        dspBassMb = dspBassMb.coerceIn(-1200, 1200),
        dspTrebleMb = dspTrebleMb.coerceIn(-1200, 1200),
        dspBalance = dspBalance.coerceIn(-100, 100),
        dspWidth = dspWidth.coerceIn(0, 200),
        dspCrossfeed = dspCrossfeed.coerceIn(0, 100),
        dspCompressor = dspCompressor.coerceIn(0, 100),
        dspFirCutoffKhz = dspFirCutoffKhz.coerceIn(8, 20),
        replayGainMode = replayGainMode.coerceIn(0, 2),
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("v", 1)
        put("id", id); put("name", name); put("description", description)
        put("isFactory", isFactory)
        put("bandsMb", JSONArray(bandsMb))
        put("eqEnabled", eqEnabled); put("eqParametric", eqParametric)
        put("parametricBands", parametricBands)
        put("bassBoost", bassBoost); put("virtualizer", virtualizer)
        put("loudnessMb", loudnessMb)
        put("dspEnabled", dspEnabled); put("dspPreampMb", dspPreampMb)
        put("dspBassMb", dspBassMb); put("dspTrebleMb", dspTrebleMb)
        put("dspBalance", dspBalance); put("dspWidth", dspWidth)
        put("dspCrossfeed", dspCrossfeed); put("dspCompressor", dspCompressor)
        put("dspLimiter", dspLimiter); put("dspNormalize", dspNormalize)
        put("dspFirEnabled", dspFirEnabled)
        put("dspFirCutoffKhz", dspFirCutoffKhz)
        put("replayGainMode", replayGainMode)
        put("createdAtMs", createdAtMs); put("updatedAtMs", updatedAtMs)
    }

    companion object {
        fun fromJson(json: String?): AdvancedEqPreset? = try {
            if (json.isNullOrBlank()) null else fromJsonObject(JSONObject(json))
        } catch (_: Exception) {
            null
        }

        fun fromJsonObject(o: JSONObject): AdvancedEqPreset? = try {
            val bandsArray = o.optJSONArray("bandsMb")
            val bands = when {
                bandsArray != null -> List(bandsArray.length()) {
                    bandsArray.optInt(it)
                }
                else -> o.optString("bandsMb", "")
                    .split(",").mapNotNull { it.trim().toIntOrNull() }
            }
            AdvancedEqPreset(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = o.optString("name", "Mi preset"),
                description = o.optString("description", ""),
                isFactory = o.optBoolean("isFactory", false),
                bandsMb = bands.ifEmpty {
                    List(AdvancedEqCanonicalFreqsHz.size) { 0 }
                },
                eqEnabled = o.optBoolean("eqEnabled", true),
                eqParametric = o.optBoolean("eqParametric", false),
                parametricBands = o.optString(
                    "parametricBands",
                    "60,0,10;230,0,10;910,0,10;3600,0,10;14000,0,10",
                ),
                bassBoost = o.optInt("bassBoost", 0),
                virtualizer = o.optInt("virtualizer", 0),
                loudnessMb = o.optInt("loudnessMb", 0),
                dspEnabled = o.optBoolean("dspEnabled", true),
                dspPreampMb = o.optInt("dspPreampMb", 0),
                dspBassMb = o.optInt("dspBassMb", 0),
                dspTrebleMb = o.optInt("dspTrebleMb", 0),
                dspBalance = o.optInt("dspBalance", 0),
                dspWidth = o.optInt("dspWidth", 100),
                dspCrossfeed = o.optInt("dspCrossfeed", 0),
                dspCompressor = o.optInt("dspCompressor", 0),
                dspLimiter = o.optBoolean("dspLimiter", true),
                dspNormalize = o.optBoolean("dspNormalize", false),
                dspFirEnabled = o.optBoolean("dspFirEnabled", false),
                dspFirCutoffKhz = o.optInt("dspFirCutoffKhz", 16),
                replayGainMode = o.optInt("replayGainMode", 0),
                createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
            ).sanitized()
        } catch (_: Exception) {
            null
        }
    }
}

/** Foto del sonido actual de [Prefs] como preset nuevo (editable). */
fun Prefs.toAdvancedEqPreset(
    name: String,
    description: String = "",
): AdvancedEqPreset = AdvancedEqPreset(
    name = name.trim().ifEmpty { "Mi preset" },
    description = description,
    isFactory = false,
    bandsMb = eqBandsMb.ifEmpty { List(AdvancedEqCanonicalFreqsHz.size) { 0 } },
    eqEnabled = eqEnabled,
    eqParametric = eqParametric,
    parametricBands = parametricBands,
    bassBoost = bassBoost,
    virtualizer = virtualizer,
    loudnessMb = loudnessMb,
    dspEnabled = dspEnabled,
    dspPreampMb = dspPreampMb,
    dspBassMb = dspBassMb,
    dspTrebleMb = dspTrebleMb,
    dspBalance = dspBalance,
    dspWidth = dspWidth,
    dspCrossfeed = dspCrossfeed,
    dspCompressor = dspCompressor,
    dspLimiter = dspLimiter,
    dspNormalize = dspNormalize,
    dspFirEnabled = dspFirEnabled,
    dspFirCutoffKhz = dspFirCutoffKhz,
    replayGainMode = replayGainMode,
).sanitized()

/**
 * Aplica [preset] sobre estas prefs. [bandsMb] deben venir ya al número
 * de bandas del dispositivo (la galería las entrega así); si se omite,
 * se usan las bandas guardadas tal cual.
 */
fun Prefs.withAdvancedEqPreset(
    preset: AdvancedEqPreset,
    bandsMb: List<Int> = preset.bandsMb,
): Prefs {
    val p = preset.sanitized()
    return copy(
        eqEnabled = p.eqEnabled,
        eqPreset = p.name,
        eqBandsMb = bandsMb.map { it.coerceIn(-1500, 1500) },
        eqParametric = p.eqParametric,
        parametricBands = p.parametricBands,
        bassBoost = p.bassBoost,
        virtualizer = p.virtualizer,
        loudnessMb = p.loudnessMb,
        dspEnabled = p.dspEnabled,
        dspPreampMb = p.dspPreampMb,
        dspBassMb = p.dspBassMb,
        dspTrebleMb = p.dspTrebleMb,
        dspBalance = p.dspBalance,
        dspWidth = p.dspWidth,
        dspCrossfeed = p.dspCrossfeed,
        dspCompressor = p.dspCompressor,
        dspLimiter = p.dspLimiter,
        dspNormalize = p.dspNormalize,
        dspFirEnabled = p.dspFirEnabled,
        dspFirCutoffKhz = p.dspFirCutoffKhz,
        replayGainMode = p.replayGainMode,
    )
}

/** Igual que la anterior, interpolando las bandas a [bandCount]. */
fun Prefs.withAdvancedEqPreset(
    preset: AdvancedEqPreset,
    bandCount: Int,
): Prefs = withAdvancedEqPreset(preset, preset.bandsFor(bandCount))

private fun advancedEqParametricFromBands(bandsMb: List<Int>): String =
    AdvancedEqCanonicalFreqsHz.mapIndexed { i, freq ->
        "$freq,${bandsMb.getOrElse(i) { 0 }},10"
    }.joinToString(";")

private fun advancedEqFactory(
    slug: String,
    name: String,
    description: String,
    bandsMb: List<Int>,
    dspPreampMb: Int = 0,
    dspBassMb: Int = 0,
    dspTrebleMb: Int = 0,
    dspWidth: Int = 100,
    dspCrossfeed: Int = 0,
    dspCompressor: Int = 0,
    bassBoost: Int = 0,
    eqEnabled: Boolean = true,
    dspEnabled: Boolean = true,
): AdvancedEqPreset = AdvancedEqPreset(
    id = "factory:$slug",
    name = name,
    description = description,
    isFactory = true,
    bandsMb = bandsMb,
    eqEnabled = eqEnabled,
    eqParametric = false,
    parametricBands = advancedEqParametricFromBands(bandsMb),
    bassBoost = bassBoost,
    dspEnabled = dspEnabled,
    dspPreampMb = dspPreampMb,
    dspBassMb = dspBassMb,
    dspTrebleMb = dspTrebleMb,
    dspWidth = dspWidth,
    dspCrossfeed = dspCrossfeed,
    dspCompressor = dspCompressor,
    dspLimiter = true,
    dspNormalize = false,
    dspFirEnabled = false,
    replayGainMode = 0,
    createdAtMs = 0L,
    updatedAtMs = 0L,
).sanitized()

/**
 * Presets de fábrica ampliados. Bandas canónicas de 5
 * (60 / 230 / 910 / 3600 / 14000 Hz, en milibeles) con un ajuste DSP
 * suave a juego y preamp negativo cuando se suben bandas, para no
 * saturar. Al aplicarlos se enciende el motor DSP propio (salvo Flat,
 * que apaga EQ y DSP y deja el sonido tal cual); el limitador queda
 * activo como red de seguridad. Para cambiar uno: duplicarlo y editar
 * la copia.
 */
val AdvancedEqFactoryPresets: List<AdvancedEqPreset> = listOf(
    advancedEqFactory(
        "rock", "Rock",
        "Guitarras con cuerpo y platillos presentes, sin tapar la voz.",
        listOf(500, 300, -100, 300, 500),
        dspPreampMb = -300, dspBassMb = 200, dspTrebleMb = 200,
        dspWidth = 110, dspCompressor = 20,
    ),
    advancedEqFactory(
        "metal", "Metal",
        "Graves y agudos agresivos con medios recortados, estilo «V».",
        listOf(600, 400, -200, 400, 600),
        dspPreampMb = -400, dspBassMb = 300, dspTrebleMb = 300,
        dspWidth = 115, dspCompressor = 35,
    ),
    advancedEqFactory(
        "pop", "Pop",
        "Voz al frente y sonido brillante, pensado para éxitos de radio.",
        listOf(-100, 200, 500, 300, -100),
        dspPreampMb = -200, dspWidth = 105, dspCompressor = 25,
    ),
    advancedEqFactory(
        "jazz", "Jazz",
        "Cálido y natural, con un poco de aire arriba y crossfeed suave.",
        listOf(400, 200, -200, 200, 400),
        dspPreampMb = -200, dspBassMb = 100, dspTrebleMb = 100,
        dspCrossfeed = 20, dspCompressor = 10,
    ),
    advancedEqFactory(
        "clasica", "Clásica",
        "Escena amplia y dinámica intacta: casi sin compresión.",
        listOf(500, 300, -200, 400, 400),
        dspPreampMb = -300, dspWidth = 110, dspCrossfeed = 15,
    ),
    advancedEqFactory(
        "electronica", "Electrónica",
        "Bombo y sintetizadores con pegada y estéreo bien abierto.",
        listOf(600, 400, -100, 200, 600),
        dspPreampMb = -400, dspBassMb = 400, dspTrebleMb = 200,
        dspWidth = 120, dspCompressor = 30,
    ),
    advancedEqFactory(
        "hip-hop", "Hip-Hop",
        "Graves profundos para el beat y voz clara encima.",
        listOf(700, 500, 0, 200, 300),
        dspPreampMb = -400, dspBassMb = 500, dspTrebleMb = 100,
        dspWidth = 105, dspCompressor = 30,
    ),
    advancedEqFactory(
        "reggaeton", "Reggaeton",
        "Dembow con peso en graves y medios-graves, perreo asegurado.",
        listOf(700, 600, 100, 300, 200),
        dspPreampMb = -400, dspBassMb = 500, dspTrebleMb = 100,
        dspCompressor = 35,
    ),
    advancedEqFactory(
        "vocal", "Vocal",
        "La voz manda: medios arriba, graves recortados, escena estrecha.",
        listOf(-300, -100, 500, 500, 200),
        dspPreampMb = -200, dspBassMb = -200, dspTrebleMb = 100,
        dspWidth = 90, dspCrossfeed = 10, dspCompressor = 20,
    ),
    advancedEqFactory(
        "acoustic", "Acoustic",
        "Guitarra y piano naturales, con detalle sin estridencia.",
        listOf(300, 100, 200, 300, 200),
        dspPreampMb = -200, dspWidth = 105, dspCrossfeed = 15,
        dspCompressor = 10,
    ),
    advancedEqFactory(
        "bass", "Bass",
        "Graves a lo grande para audífonos flojos de bajo; ojo con saturar.",
        listOf(800, 600, 100, -100, -200),
        dspPreampMb = -500, dspBassMb = 600, dspTrebleMb = -100,
        dspWidth = 95, dspCompressor = 20, bassBoost = 500,
    ),
    advancedEqFactory(
        "flat", "Flat",
        "Sin ecualizar: apaga EQ y DSP y deja la canción tal cual es.",
        listOf(0, 0, 0, 0, 0),
        eqEnabled = false, dspEnabled = false,
    ),
)

/** Explicación sencilla de un efecto, para mostrar en la UI. */
data class AdvancedEqEffectInfo(
    val id: String,
    val title: String,
    val description: String,
    val tip: String = "",
)

/** Qué hace cada efecto, en español sencillo. */
val AdvancedEqEffectInfos: List<AdvancedEqEffectInfo> = listOf(
    AdvancedEqEffectInfo(
        "eq_grafico", "EQ gráfico",
        "Sube o baja grupos de sonidos con los sliders: a la izquierda " +
            "los graves (bombo, bajo), en medio la voz y a la derecha " +
            "los agudos (platillos, brillo).",
        "Mueve de a poco: ±3 dB ya se nota mucho.",
    ),
    AdvancedEqEffectInfo(
        "eq_parametrico", "EQ paramétrico",
        "Como el gráfico, pero tú eliges el punto exacto: frecuencia " +
            "(dónde), ganancia (cuánto sube o baja) y Q (qué tan ancho " +
            "es el ajuste). Sirve para corregir un pico molesto sin " +
            "tocar lo demás.",
        "Q alto = ajuste fino y estrecho; Q bajo = ajuste ancho y suave.",
    ),
    AdvancedEqEffectInfo(
        "preamp", "Preamp",
        "Volumen general antes de los demás efectos. Si subes muchas " +
            "bandas, baja el preamp para que el sonido no sature ni " +
            "distorsione.",
        "Regla práctica: baja el preamp lo mismo que tu banda más alta.",
    ),
    AdvancedEqEffectInfo(
        "graves", "Graves (bass shelf)",
        "Sube o baja de golpe todo el bajo por debajo de unos 200 Hz: " +
            "más pegada y cuerpo, o menos si el bajo tapa la voz.",
        "En altavoz de teléfono, mucho grave solo hace ruido: mejor poco.",
    ),
    AdvancedEqEffectInfo(
        "agudos", "Agudos (treble shelf)",
        "Sube o baja todo el brillo por encima de unos 6 kHz: detalle " +
            "y aire, o menos si suena chillón y cansa el oído.",
        "Si las «s» de la voz duelen, baja un poco los agudos.",
    ),
    AdvancedEqEffectInfo(
        "width", "Ancho estéreo (stereo width)",
        "Qué tan separados suenan izquierda y derecha. 100% es lo " +
            "normal; más abre la escena y más de 150% puede sonar raro " +
            "y hueco; menos acerca todo al centro, hasta mono en 0%.",
        "Para canciones viejas o en mono, prueba 120–140%.",
    ),
    AdvancedEqEffectInfo(
        "crossfeed", "Crossfeed",
        "Mezcla un poco de cada oído al otro, como escuchar bocinas en " +
            "un cuarto. En audífonos quita esa sensación de sonido " +
            "pegado dentro de la cabeza y cansa menos.",
        "Con audífonos, 20–40% suele sentirse natural.",
    ),
    AdvancedEqEffectInfo(
        "compresor", "Compresor",
        "Acerca lo fuerte y lo suave: sube los pasajes bajitos y " +
            "controla los picos. Útil en la calle o el transporte para " +
            "no perder detalle.",
        "Mucho compresor aplasta la música y le quita vida.",
    ),
    AdvancedEqEffectInfo(
        "limitador", "Limitador",
        "Techo de seguridad: impide que el volumen pase del máximo y " +
            "distorsione (clipping) cuando subes EQ y preamp. Déjalo " +
            "encendido casi siempre.",
        "Solo apágalo si buscas el sonido crudo y controlas el preamp.",
    ),
    AdvancedEqEffectInfo(
        "replaygain", "ReplayGain",
        "Iguala el volumen entre canciones usando la etiqueta de " +
            "ganancia guardada en cada archivo: por canción nivela " +
            "todas; por álbum respeta que un disco suene más fuerte que " +
            "otro a propósito.",
        "Si tus archivos no traen la etiqueta, no hace nada: usa la " +
            "normalización.",
    ),
    AdvancedEqEffectInfo(
        "normalizacion", "Normalización automática",
        "Mide el volumen de lo que suena y lo ajusta solo para que " +
            "todas las canciones se oigan parecido de fuerte, sin " +
            "necesitar etiquetas.",
        "Puede subir también el ruido en grabaciones viejas.",
    ),
    AdvancedEqEffectInfo(
        "balance", "Balance",
        "Mueve el sonido hacia la izquierda o la derecha. En el centro " +
            "ambos oídos suenan igual.",
        "Útil si un audífono suena más bajo que el otro.",
    ),
    AdvancedEqEffectInfo(
        "fir", "Filtro FIR (fase lineal)",
        "Filtro fino que suaviza el extremo agudo por encima del corte " +
            "elegido sin torcer la fase, o sea sin mover el «tiempo» de " +
            "cada frecuencia. Es un ajuste de purista: el cambio es " +
            "sutil y gasta un poco más de batería.",
        "Corte en 16 kHz es un buen punto de partida; si no notas " +
            "diferencia, déjalo apagado.",
    ),
)

fun advancedEqEffectInfo(id: String): AdvancedEqEffectInfo? =
    AdvancedEqEffectInfos.firstOrNull { it.id == id }

/**
 * Almacén de presets del usuario: JSON en un SharedPreferences propio,
 * sin límite de cantidad. Los de fábrica no se guardan aquí.
 * Todas las operaciones devuelven el resultado ya persistido.
 */
class AdvancedEqPresetStore(context: Context) {
    private val sp = context.getSharedPreferences(
        "advanced_eq_presets_v1", Context.MODE_PRIVATE,
    )

    @Synchronized
    fun loadUserPresets(): List<AdvancedEqPreset> {
        val raw = sp.getString(KEY_USER_PRESETS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                array.optJSONObject(i)?.let { AdvancedEqPreset.fromJsonObject(it) }
            }.filterNotNull()
                .filter { !it.isFactory }
                .distinctBy { it.id }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Guarda la lista completa (sin tope). Filtra fábrica y duplicados. */
    @Synchronized
    fun saveUserPresets(presets: List<AdvancedEqPreset>) {
        val clean = presets.filter { !it.isFactory }
            .map { it.sanitized() }
            .distinctBy { it.id }
        val array = JSONArray()
        clean.forEach { array.put(it.toJson()) }
        sp.edit().putString(KEY_USER_PRESETS, array.toString()).apply()
    }

    /**
     * Nombre libre para un preset nuevo: si [desired] ya existe (entre
     * los del usuario o los de fábrica) agrega « (2)», « (3)», etc.
     */
    @Synchronized
    fun uniqueName(desired: String, excludeId: String? = null): String {
        val base = desired.trim().ifEmpty { "Mi preset" }
        val taken = (AdvancedEqFactoryPresets + loadUserPresets())
            .filter { it.id != excludeId }
            .map { it.name.lowercase(Locale.ROOT) }
            .toSet()
        if (base.lowercase(Locale.ROOT) !in taken) return base
        var n = 2
        while ("$base ($n)".lowercase(Locale.ROOT) in taken) n++
        return "$base ($n)"
    }

    /** Crea un preset editable desde una foto de ajustes y lo guarda. */
    @Synchronized
    fun create(name: String, snapshot: AdvancedEqPreset): AdvancedEqPreset {
        val now = System.currentTimeMillis()
        val preset = snapshot.copy(
            id = UUID.randomUUID().toString(),
            name = uniqueName(name),
            isFactory = false,
            createdAtMs = now,
            updatedAtMs = now,
        ).sanitized()
        saveUserPresets(loadUserPresets() + preset)
        return preset
    }

    /** Crea un preset editable desde el sonido actual de [prefs]. */
    fun createFromPrefs(name: String, prefs: Prefs): AdvancedEqPreset =
        create(name, prefs.toAdvancedEqPreset(name))

    /**
     * Duplica cualquier preset (de fábrica o propio) como preset
     * editable nuevo. Sin [newName] se llama «<nombre> copia».
     */
    @Synchronized
    fun duplicate(
        source: AdvancedEqPreset,
        newName: String = "${source.name} copia",
    ): AdvancedEqPreset = create(newName, source)

    /** Renombra un preset propio; null si no existe o el nombre va vacío. */
    @Synchronized
    fun rename(id: String, newName: String): AdvancedEqPreset? {
        if (newName.isBlank()) return null
        val presets = loadUserPresets()
        val current = presets.firstOrNull { it.id == id } ?: return null
        val renamed = current.copy(
            name = uniqueName(newName, excludeId = id),
            updatedAtMs = System.currentTimeMillis(),
        ).sanitized()
        saveUserPresets(presets.map { if (it.id == id) renamed else it })
        return renamed
    }

    /**
     * Guarda los cambios de un preset propio ya existente (guardado
     * automático al editar). Null si es de fábrica o ya no existe:
     * para editar uno de fábrica primero hay que duplicarlo.
     */
    @Synchronized
    fun update(preset: AdvancedEqPreset): AdvancedEqPreset? {
        if (preset.isFactory) return null
        val presets = loadUserPresets()
        if (presets.none { it.id == preset.id }) return null
        val saved = preset.copy(
            updatedAtMs = System.currentTimeMillis(),
        ).sanitized()
        saveUserPresets(presets.map { if (it.id == saved.id) saved else it })
        return saved
    }

    /** Elimina un preset propio. Los de fábrica no se pueden eliminar. */
    @Synchronized
    fun delete(id: String): Boolean {
        val presets = loadUserPresets()
        if (presets.none { it.id == id }) return false
        saveUserPresets(presets.filter { it.id != id })
        return true
    }

    companion object {
        private const val KEY_USER_PRESETS = "user_presets_json"
    }
}

private fun advancedEqFormatDb(mb: Int): String =
    String.format(Locale.US, "%+.1f dB", mb / 100f)

private fun advancedEqBandLabel(index: Int, bandCount: Int): String {
    if (bandCount != AdvancedEqCanonicalFreqsHz.size) return "Banda ${index + 1}"
    val freq = AdvancedEqCanonicalFreqsHz[index]
    return if (freq >= 1000) {
        String.format(Locale.US, "%.1f kHz", freq / 1000f)
    } else {
        "$freq Hz"
    }
}

/** Descripción sencilla de un efecto por su id (ver [AdvancedEqEffectInfos]). */
@Composable
fun AdvancedEqEffectDescription(
    effectId: String,
    modifier: Modifier = Modifier,
) {
    val info = advancedEqEffectInfo(effectId) ?: return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(info.title, style = MaterialTheme.typography.titleSmall)
        Text(
            info.description,
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText,
        )
        if (info.tip.isNotEmpty()) {
            Text(
                "Consejo: ${info.tip}",
                style = MaterialTheme.typography.bodySmall,
                color = LocalDesignTokens.current.mutedText,
            )
        }
    }
}

/** Lista completa de «qué hace cada efecto», en español sencillo. */
@Composable
fun AdvancedEqEffectHelp(modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AdvancedEqEffectInfos.forEach { info ->
            AdvancedEqEffectDescription(info.id)
        }
    }
}

@Composable
private fun AdvancedEqBandBars(preset: AdvancedEqPreset) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        preset.bandsMb.forEach { mb ->
            val fraction = (kotlin.math.abs(mb) / 1500f).coerceIn(0f, 1f)
            Box(
                modifier = Modifier.width(10.dp).height(34.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    modifier = Modifier
                        .width(8.dp)
                        .height((4f + fraction * 30f).dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (mb >= 0) {
                                // Referencia EQ: barras en acento; negativo = error.
                                Brush.verticalGradient(
                                    listOf(
                                        LocalDesignTokens.current.semantic.accent,
                                        LocalDesignTokens.current.semantic.primary,
                                    ),
                                )
                            } else {
                                Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.error,
                                        MaterialTheme.colorScheme.error,
                                    ),
                                )
                            },
                        ),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvancedEqPresetCard(
    preset: AdvancedEqPreset,
    selected: Boolean,
    onApply: () -> Unit,
    onDuplicate: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                LocalDesignTokens.current.semantic.accent.copy(alpha = 0.22f)
            } else {
                LocalDesignTokens.current.glassCard
            },
        ),
        shape = RoundedCornerShape(LocalDesignTokens.current.component.cardRadius),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    preset.name + if (selected) " ✓" else "",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (preset.isFactory) "De fábrica" else "Mío",
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalDesignTokens.current.mutedText,
                )
            }
            if (preset.description.isNotEmpty()) {
                Text(
                    preset.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDesignTokens.current.mutedText,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                AdvancedEqBandBars(preset)
                Text(
                    preset.bandsMb.joinToString(" · ") { advancedEqFormatDb(it) },
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalDesignTokens.current.mutedText,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onApply) { Text("Aplicar") }
                if (onEdit != null) {
                    TextButton(onClick = onEdit) { Text("Editar") }
                }
                TextButton(onClick = onDuplicate) { Text("Duplicar") }
                if (onRename != null) {
                    TextButton(onClick = onRename) { Text("Renombrar") }
                }
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("Eliminar") }
                }
            }
        }
    }
}

@Composable
private fun AdvancedEqSlider(
    label: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    format: (Int) -> String,
    onChange: (Int) -> Unit,
) {
    Text(
        "$label: ${format(value)}",
        style = MaterialTheme.typography.titleSmall,
    )
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.toInt()) },
        valueRange = range,
        colors = SliderDefaults.colors(
            thumbColor = LocalDesignTokens.current.semantic.accent,
            activeTrackColor = LocalDesignTokens.current.semantic.bar,
            inactiveTrackColor = LocalDesignTokens.current.semantic.border.copy(alpha = 0.45f),
        ),
    )
}

@Composable
private fun AdvancedEqSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Editor de un preset propio. Cada cambio llama a [onEdit] al momento;
 * quien lo usa (la galería) lo guarda automáticamente y, si
 * [listenWhileEditing], lo aplica para escucharlo en vivo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvancedEqPresetEditor(
    preset: AdvancedEqPreset,
    listenWhileEditing: Boolean,
    onListenWhileEditingChange: (Boolean) -> Unit,
    onEdit: (AdvancedEqPreset) -> Unit,
    onApply: () -> Unit,
    onClose: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Editar preset: ${preset.name}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) { Text("Cerrar editor") }
        }
        Text(
            "Cada cambio se guarda solo en este preset, sin botón de " +
                "guardar. Los puntos paramétricos (frecuencia, ganancia " +
                "y Q) se ajustan en la sección paramétrica del diálogo.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText,
        )
        AdvancedEqSwitchRow(
            "Escuchar cambios al editar",
            listenWhileEditing,
            onListenWhileEditingChange,
        )
        AdvancedEqSwitchRow(
            "EQ paramétrico",
            preset.eqParametric,
        ) { onEdit(preset.copy(eqParametric = it, eqEnabled = true)) }

        Text("Bandas", style = MaterialTheme.typography.titleSmall)
        preset.bandsMb.forEachIndexed { index, level ->
            AdvancedEqSlider(
                advancedEqBandLabel(index, preset.bandsMb.size),
                level,
                -1500f..1500f,
                { advancedEqFormatDb(it) },
            ) { newLevel ->
                val newBands = preset.bandsMb.toMutableList()
                newBands[index] = newLevel
                onEdit(
                    preset.copy(
                        bandsMb = newBands,
                        parametricBands = if (
                            newBands.size == AdvancedEqCanonicalFreqsHz.size
                        ) {
                            advancedEqParametricFromBands(newBands)
                        } else {
                            preset.parametricBands
                        },
                        eqEnabled = true,
                        dspEnabled = true,
                    ),
                )
            }
        }

        Text("Efectos DSP", style = MaterialTheme.typography.titleSmall)
        AdvancedEqSlider(
            "Preamp", preset.dspPreampMb, -1500f..1500f,
            { advancedEqFormatDb(it) },
        ) { onEdit(preset.copy(dspPreampMb = it, eqEnabled = true, dspEnabled = true)) }
        AdvancedEqSlider(
            "Graves (shelf)", preset.dspBassMb, -1200f..1200f,
            { advancedEqFormatDb(it) },
        ) { onEdit(preset.copy(dspBassMb = it, eqEnabled = true, dspEnabled = true)) }
        AdvancedEqSlider(
            "Agudos (shelf)", preset.dspTrebleMb, -1200f..1200f,
            { advancedEqFormatDb(it) },
        ) { onEdit(preset.copy(dspTrebleMb = it, eqEnabled = true, dspEnabled = true)) }
        AdvancedEqSlider(
            "Balance", preset.dspBalance, -100f..100f,
            {
                if (it == 0) "centro"
                else if (it < 0) "izquierda ${-it}%"
                else "derecha $it%"
            },
        ) { onEdit(preset.copy(dspBalance = it, eqEnabled = true, dspEnabled = true)) }
        AdvancedEqSlider(
            "Ancho estéreo", preset.dspWidth, 0f..200f, { "$it%" },
        ) { onEdit(preset.copy(dspWidth = it, eqEnabled = true, dspEnabled = true)) }
        AdvancedEqSlider(
            "Crossfeed (audífonos)", preset.dspCrossfeed, 0f..100f, { "$it%" },
        ) { onEdit(preset.copy(dspCrossfeed = it, eqEnabled = true, dspEnabled = true)) }
        AdvancedEqSlider(
            "Compresor suave", preset.dspCompressor, 0f..100f, { "$it%" },
        ) { onEdit(preset.copy(dspCompressor = it, eqEnabled = true, dspEnabled = true)) }
        AdvancedEqSwitchRow("Limitador anti-clipping", preset.dspLimiter) {
            onEdit(preset.copy(dspLimiter = it))
        }
        AdvancedEqSwitchRow("Normalización automática", preset.dspNormalize) {
            onEdit(preset.copy(dspNormalize = it))
        }
        AdvancedEqSwitchRow("Filtro FIR fase lineal", preset.dspFirEnabled) {
            onEdit(preset.copy(dspFirEnabled = it))
        }
        if (preset.dspFirEnabled) {
            AdvancedEqSlider(
                "Corte FIR", preset.dspFirCutoffKhz, 8f..20f, { "$it kHz" },
            ) { onEdit(preset.copy(dspFirCutoffKhz = it)) }
        }
        Text("ReplayGain", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Apagado", "Por canción", "Por álbum")
                .forEachIndexed { mode, label ->
                    FilterChip(
                        selected = preset.replayGainMode == mode,
                        onClick = { onEdit(preset.copy(replayGainMode = mode)) },
                        label = { Text(label) },
                    )
                }
        }
        TextButton(onClick = onApply) { Text("Aplicar ahora") }
    }
}

/**
 * Galería y gestor de presets reutilizable: presets de fábrica +
 * presets propios ilimitados (crear desde el ajuste actual o vacío,
 * duplicar, renombrar, editar con guardado automático y eliminar).
 *
 * No toca [Prefs] directamente: al aplicar llama a [onApply] con el
 * preset completo (bandas + ajustes DSP) y las bandas ya interpoladas
 * a [bandCount], para que el padre haga
 * `update(prefs.withAdvancedEqPreset(preset, bandsMb))`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdvancedEqPresetGallery(
    currentPrefs: Prefs,
    bandCount: Int,
    onApply: (preset: AdvancedEqPreset, bandsMb: List<Int>) -> Unit,
    modifier: Modifier = Modifier,
    store: AdvancedEqPresetStore? = null,
) {
    val context = LocalContext.current
    val presetStore = remember(store, context) {
        store ?: AdvancedEqPresetStore(context)
    }
    var userPresets by remember(presetStore) {
        mutableStateOf(presetStore.loadUserPresets())
    }
    var query by remember { mutableStateOf("") }
    var showHelp by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<AdvancedEqPreset?>(null) }
    var listenWhileEditing by remember { mutableStateOf(true) }
    // 0 = sin diálogo, 1 = crear desde ajuste actual, 2 = crear vacío.
    var createMode by remember { mutableStateOf(0) }
    var createName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<AdvancedEqPreset?>(null) }
    var renameName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<AdvancedEqPreset?>(null) }

    fun refresh() {
        userPresets = presetStore.loadUserPresets()
    }
    fun apply(preset: AdvancedEqPreset) {
        onApply(preset, preset.bandsFor(bandCount))
    }
    fun matches(preset: AdvancedEqPreset): Boolean {
        val q = query.trim()
        return q.isEmpty() ||
            preset.name.contains(q, ignoreCase = true) ||
            preset.description.contains(q, ignoreCase = true)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Presets", style = MaterialTheme.typography.titleMedium)
        val current = editing
        if (current != null) {
            AdvancedEqPresetEditor(
                preset = current,
                listenWhileEditing = listenWhileEditing,
                onListenWhileEditingChange = { listenWhileEditing = it },
                onEdit = { updated ->
                    // Guardado automático: cada cambio se persiste ya.
                    val saved = presetStore.update(updated) ?: updated
                    editing = saved
                    refresh()
                    if (listenWhileEditing) apply(saved)
                },
                onApply = { apply(current) },
                onClose = { editing = null },
            )
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Buscar preset") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    createName = ""
                    createMode = 1
                }) { Text("Guardar ajuste actual") }
                TextButton(onClick = {
                    createName = ""
                    createMode = 2
                }) { Text("Nuevo vacío") }
                TextButton(onClick = { showHelp = !showHelp }) {
                    Text(if (showHelp) "Ocultar ayuda" else "Qué hace cada efecto")
                }
            }
            if (showHelp) {
                AdvancedEqEffectHelp()
            }

            Text(
                "Mis presets (${userPresets.size}, sin límite)",
                style = MaterialTheme.typography.titleSmall,
            )
            val visibleUser = userPresets.filter { matches(it) }
            if (visibleUser.isEmpty()) {
                Text(
                    if (userPresets.isEmpty()) {
                        "Todavía no tienes presets propios. Guarda el ajuste " +
                            "actual o duplica uno de fábrica y edítalo a tu gusto."
                    } else {
                        "Ningún preset propio coincide con la búsqueda."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDesignTokens.current.mutedText,
                )
            }
            visibleUser.forEach { preset ->
                AdvancedEqPresetCard(
                    preset = preset,
                    selected = currentPrefs.eqPreset == preset.name,
                    onApply = { apply(preset) },
                    onDuplicate = {
                        editing = presetStore.duplicate(preset)
                        refresh()
                    },
                    onEdit = { editing = preset },
                    onRename = {
                        renameTarget = preset
                        renameName = preset.name
                    },
                    onDelete = { deleteTarget = preset },
                )
            }

            Text("De fábrica", style = MaterialTheme.typography.titleSmall)
            val visibleFactory = AdvancedEqFactoryPresets.filter { matches(it) }
            if (visibleFactory.isEmpty()) {
                Text(
                    "Ningún preset de fábrica coincide con la búsqueda.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDesignTokens.current.mutedText,
                )
            }
            visibleFactory.forEach { preset ->
                AdvancedEqPresetCard(
                    preset = preset,
                    selected = currentPrefs.eqPreset == preset.name,
                    onApply = { apply(preset) },
                    onDuplicate = {
                        // Duplicar abre el editor de la copia editable.
                        editing = presetStore.duplicate(preset)
                        refresh()
                    },
                )
            }
        }
    }

    if (createMode != 0) {
        AlertDialog(
            onDismissRequest = { createMode = 0 },
            title = {
                Text(
                    if (createMode == 1) {
                        "Guardar ajuste actual"
                    } else {
                        "Nuevo preset vacío"
                    },
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (createMode == 1) {
                            "Se guarda la foto completa: bandas y ajustes DSP actuales."
                        } else {
                            "Empieza plano y se abre el editor para ajustarlo."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = createName,
                        onValueChange = { createName = it },
                        label = { Text("Nombre del preset") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = createName.trim().ifEmpty { "Mi preset" }
                        val created = if (createMode == 1) {
                            presetStore.createFromPrefs(name, currentPrefs)
                        } else {
                            val flat = AdvancedEqFactoryPresets
                                .first { it.name == "Flat" }
                            presetStore.create(name, flat)
                        }
                        refresh()
                        if (createMode == 1) {
                            apply(created)
                        } else {
                            editing = created
                        }
                        createMode = 0
                    },
                ) { Text("Crear") }
            },
            dismissButton = {
                TextButton(onClick = { createMode = 0 }) { Text("Cancelar") }
            },
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Renombrar preset") },
            text = {
                OutlinedTextField(
                    value = renameName,
                    onValueChange = { renameName = it },
                    label = { Text("Nombre del preset") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameName.isNotBlank()) {
                            presetStore.rename(target.id, renameName)
                            refresh()
                        }
                        renameTarget = null
                    },
                ) { Text("Renombrar") }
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
            title = { Text("Eliminar preset") },
            text = {
                Text(
                    "¿Eliminar «${target.name}»? El sonido actual no cambia; " +
                        "solo se borra el preset guardado.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        presetStore.delete(target.id)
                        refresh()
                        deleteTarget = null
                    },
                ) { Text("Eliminar") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancelar")
                }
            },
        )
    }
}
