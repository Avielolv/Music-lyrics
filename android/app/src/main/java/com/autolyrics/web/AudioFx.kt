package com.autolyrics.web

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer

/**
 * Mejoras de audio estilo Poweramp usando los efectos del sistema
 * (android.media.audiofx) sobre la sesión de audio de ExoPlayer:
 * ecualizador multibanda, bass boost, virtualizer (espacial) y
 * loudness/preamp. Es procesamiento en tiempo real del propio Android,
 * sin binarios externos.
 */
object AudioFx {
    private var sessionId: Int = 0
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var cachedBandInfo: List<BandInfo>? = null

    /** Estado para la pantalla de diagnóstico. */
    @Volatile
    var status: String = "sin sesión"
        private set

    data class BandInfo(val index: Int, val centerFreqHz: Int, val minMb: Int, val maxMb: Int)

    /**
     * Bandas reales del ecualizador del dispositivo (para la UI).
     * Cacheado: antes se creaba un Equalizer nuevo en cada llamada, y
     * DspNative.apply lo pedía en cada movimiento de slider.
     */
    fun bandInfo(): List<BandInfo> {
        cachedBandInfo?.let { return it }
        val bands = try {
            val eq = Equalizer(0, 0)
            val range = eq.bandLevelRange
            val result = (0 until eq.numberOfBands).map { i ->
                BandInfo(
                    index = i,
                    centerFreqHz = eq.getCenterFreq(i.toShort()) / 1000,
                    minMb = range[0].toInt(),
                    maxMb = range[1].toInt(),
                )
            }
            eq.release()
            result
        } catch (_: Exception) {
            // Respaldo típico de 5 bandas si el dispositivo no lo expone.
            listOf(60, 230, 910, 3600, 14000).mapIndexed { i, f ->
                BandInfo(i, f, -1500, 1500)
            }
        }
        cachedBandInfo = bands
        return bands
    }

    fun attach(newSessionId: Int, prefs: Prefs) {
        if (newSessionId == 0) return
        if (newSessionId != sessionId) {
            release()
            sessionId = newSessionId
        }
        apply(prefs)
    }

    fun apply(prefs: Prefs) {
        DspState.refresh(prefs)
        if (sessionId == 0) {
            status = "sin sesión de audio"
            return
        }
        val systemFx = prefs.eqEnabled && !prefs.dspEnabled
        if (!systemFx) {
            // Etapa 1: con el DSP propio mandando (o las mejoras
            // apagadas), los efectos del sistema se LIBERAN, no solo se
            // desactivan: en algunos OEM (MIUI incluido) un efecto
            // creado aunque esté apagado añade latencia y glitches.
            // Al volver a los efectos del sistema se recrean al momento
            // sobre la misma sesión (bypass/recuperación en un toque).
            releaseEffects()
            status = if (prefs.dspEnabled && prefs.eqEnabled) {
                "liberados (manda el DSP propio)"
            } else {
                "liberados (mejoras apagadas)"
            }
            return
        }
        status = "activos (efectos del sistema)"
        try {
            if (equalizer == null) equalizer = Equalizer(0, sessionId)
            equalizer?.let { eq ->
                eq.enabled = true
                run {
                    val range = eq.bandLevelRange
                    for (i in 0 until eq.numberOfBands) {
                        val level = prefs.eqBandsMb.getOrElse(i) { 0 }
                            .coerceIn(range[0].toInt(), range[1].toInt())
                        eq.setBandLevel(i.toShort(), level.toShort())
                    }
                }
            }
        } catch (_: Exception) {
        }
        try {
            if (bassBoost == null) bassBoost = BassBoost(0, sessionId)
            bassBoost?.let {
                it.enabled = prefs.bassBoost > 0
                if (it.strengthSupported) {
                    it.setStrength(prefs.bassBoost.coerceIn(0, 1000).toShort())
                }
            }
        } catch (_: Exception) {
        }
        try {
            if (virtualizer == null) virtualizer = Virtualizer(0, sessionId)
            virtualizer?.let {
                it.enabled = prefs.virtualizer > 0
                if (it.strengthSupported) {
                    it.setStrength(prefs.virtualizer.coerceIn(0, 1000).toShort())
                }
            }
        } catch (_: Exception) {
        }
        try {
            if (loudness == null) loudness = LoudnessEnhancer(sessionId)
            loudness?.let {
                it.enabled = prefs.loudnessMb != 0
                it.setTargetGain(prefs.loudnessMb.coerceIn(-1000, 1500))
            }
        } catch (_: Exception) {
        }
    }

    /** Libera los efectos pero conserva la sesión para recrearlos. */
    private fun releaseEffects() {
        listOf(equalizer, bassBoost, virtualizer, loudness).forEach {
            try {
                it?.release()
            } catch (_: Exception) {
            }
        }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudness = null
    }

    fun release() {
        releaseEffects()
        sessionId = 0
        status = "sin sesión"
    }
}

/** Presets de ecualizador en milibeles para 5 bandas; se interpolan si hay más. */
val EqPresets: Map<String, List<Int>> = linkedMapOf(
    "Plano" to listOf(0, 0, 0, 0, 0),
    "Rock" to listOf(500, 300, -100, 300, 500),
    "Pop" to listOf(-100, 200, 500, 300, -100),
    "Jazz" to listOf(400, 200, -200, 200, 400),
    "Clásica" to listOf(500, 300, -200, 400, 400),
    "Graves" to listOf(700, 500, 100, -100, -200),
    "Voces" to listOf(-300, -100, 500, 400, 100),
    "Electrónica" to listOf(600, 400, -100, 200, 600),
    "Acústico" to listOf(300, 100, 200, 300, 200),
)

fun presetForBands(name: String, bandCount: Int): List<Int> {
    val base = EqPresets[name] ?: return List(bandCount) { 0 }
    if (bandCount <= 1) return List(bandCount) { base.firstOrNull() ?: 0 }
    return List(bandCount) { i ->
        val pos = i.toFloat() / (bandCount - 1) * (base.size - 1)
        val low = pos.toInt().coerceIn(0, base.lastIndex)
        val high = (low + 1).coerceAtMost(base.lastIndex)
        val frac = pos - low
        (base[low] * (1 - frac) + base[high] * frac).toInt()
    }
}

fun applyAudioPrefs(context: Context, prefs: Prefs) {
    PrefsStore(context).save(prefs)
    AudioFx.apply(prefs)
}
