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

    data class BandInfo(val index: Int, val centerFreqHz: Int, val minMb: Int, val maxMb: Int)

    /** Bandas reales del ecualizador del dispositivo (para la UI). */
    fun bandInfo(): List<BandInfo> {
        return try {
            val eq = Equalizer(0, 0)
            val range = eq.bandLevelRange
            val bands = (0 until eq.numberOfBands).map { i ->
                BandInfo(
                    index = i,
                    centerFreqHz = eq.getCenterFreq(i.toShort()) / 1000,
                    minMb = range[0].toInt(),
                    maxMb = range[1].toInt(),
                )
            }
            eq.release()
            bands
        } catch (_: Exception) {
            // Respaldo típico de 5 bandas si el dispositivo no lo expone.
            listOf(60, 230, 910, 3600, 14000).mapIndexed { i, f ->
                BandInfo(i, f, -1500, 1500)
            }
        }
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
        // Con el motor DSP propio activo, los efectos del sistema se
        // apagan para no procesar dos veces.
        DspState.refresh(prefs)
        if (sessionId == 0) return
        val systemFx = prefs.eqEnabled && !prefs.dspEnabled
        try {
            if (equalizer == null) equalizer = Equalizer(0, sessionId)
            equalizer?.let { eq ->
                eq.enabled = systemFx
                if (systemFx) {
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
                it.enabled = systemFx && prefs.bassBoost > 0
                if (it.strengthSupported) {
                    it.setStrength(prefs.bassBoost.coerceIn(0, 1000).toShort())
                }
            }
        } catch (_: Exception) {
        }
        try {
            if (virtualizer == null) virtualizer = Virtualizer(0, sessionId)
            virtualizer?.let {
                it.enabled = systemFx && prefs.virtualizer > 0
                if (it.strengthSupported) {
                    it.setStrength(prefs.virtualizer.coerceIn(0, 1000).toShort())
                }
            }
        } catch (_: Exception) {
        }
        try {
            if (loudness == null) loudness = LoudnessEnhancer(sessionId)
            loudness?.let {
                it.enabled = systemFx && prefs.loudnessMb != 0
                it.setTargetGain(prefs.loudnessMb.coerceIn(-1000, 1500))
            }
        } catch (_: Exception) {
        }
    }

    fun release() {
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
        sessionId = 0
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
