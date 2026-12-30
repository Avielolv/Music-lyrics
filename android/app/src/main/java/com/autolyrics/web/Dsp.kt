package com.autolyrics.web

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Motor DSP propio (Fase 3 Hi-Fi): cadena C++ vía JNI (dsp_engine.cpp)
 * integrada como AudioProcessor de Media3. Apagado = bypass total y se
 * vuelve a los efectos del sistema (AudioFx); encendido, AudioFx se
 * apaga para no duplicar procesamiento.
 */
object DspNative {
    val available: Boolean = try {
        System.loadLibrary("avutil")
        System.loadLibrary("swresample")
        System.loadLibrary("avcodec")
        System.loadLibrary("ffmpeg_bridge")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    external fun nativeConfigure(sampleRate: Int, channels: Int)
    external fun nativeSetParams(
        enabled: Boolean,
        preampDb: Float,
        eqFreqs: FloatArray,
        eqGainsDb: FloatArray,
        eqQs: FloatArray,
        bassDb: Float,
        trebleDb: Float,
        balance: Float,
        width: Float,
        crossfeed: Float,
        compAmount: Float,
        limiter: Boolean,
        normalize: Boolean,
        firEnabled: Boolean,
        firCutoffHz: Float,
    )
    external fun nativeProcess(buffer: ByteBuffer, bytes: Int, isFloat: Boolean)
    external fun nativeReset()

    /** Aplica las preferencias al motor nativo. */
    fun apply(prefs: Prefs) {
        if (!available) return
        val freqs: FloatArray
        val gains: FloatArray
        val qs: FloatArray
        if (prefs.eqParametric) {
            val points = parseParametric(prefs.parametricBands)
            freqs = points.map { it.first.toFloat() }.toFloatArray()
            gains = points.map { it.second / 100f }.toFloatArray()
            qs = points.map { (it.third / 10f).coerceIn(0.3f, 8f) }.toFloatArray()
        } else {
            val bands = AudioFx.bandInfo()
            freqs = bands.map { it.centerFreqHz.toFloat() }.toFloatArray()
            gains = bands.map { prefs.eqBandsMb.getOrElse(it.index) { 0 } / 100f }
                .toFloatArray()
            qs = FloatArray(bands.size) { 1.0f }
        }
        nativeSetParams(
            enabled = prefs.dspEnabled && prefs.eqEnabled,
            // Loudness heredado suma al preamp, pero acotado: sin tope
            // llegaba a +15 dB y saturaba la cadena.
            preampDb = (prefs.dspPreampMb / 100f + prefs.loudnessMb / 100f)
                .coerceIn(-12f, 6f),
            eqFreqs = freqs,
            eqGainsDb = gains,
            eqQs = qs,
            // El bass boost clásico también alimenta el shelf de graves.
            bassDb = (prefs.dspBassMb / 100f + prefs.bassBoost / 1000f * 9f)
                .coerceIn(-12f, 9f),
            trebleDb = prefs.dspTrebleMb / 100f,
            balance = prefs.dspBalance / 100f,
            width = prefs.dspWidth / 100f,
            crossfeed = prefs.dspCrossfeed / 100f,
            compAmount = prefs.dspCompressor / 100f,
            limiter = prefs.dspLimiter,
            normalize = prefs.dspNormalize,
            firEnabled = prefs.dspFirEnabled,
            firCutoffHz = prefs.dspFirCutoffKhz * 1000f,
        )
    }
}

/** AudioProcessor de Media3 que pasa el PCM por el motor DSP nativo. */
class DspAudioProcessor : BaseAudioProcessor() {
    private var isFloat = false
    private var channels = 2
    private var sampleRate = 44100
    private var scratch: ByteBuffer? = null

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        isFloat = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> false
            C.ENCODING_PCM_FLOAT -> true
            else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        sampleRate = inputAudioFormat.sampleRate
        AudioLevels.sampleRate = sampleRate
        if (DspNative.available) {
            DspNative.nativeConfigure(
                inputAudioFormat.sampleRate,
                inputAudioFormat.channelCount,
            )
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val output = replaceOutputBuffer(remaining)
        output.put(inputBuffer)
        output.flip()
        if (DspNative.available && DspState.enabled) {
            // El JNI necesita buffer directo; el de salida puede no serlo.
            var direct = scratch
            if (direct == null || direct.capacity() < remaining) {
                direct = ByteBuffer.allocateDirect(remaining)
                    .order(ByteOrder.nativeOrder())
                scratch = direct
            }
            direct.clear()
            direct.put(output.duplicate())
            direct.flip()
            DspNative.nativeProcess(direct, remaining, isFloat)
            output.clear()
            output.put(direct)
            output.flip()
        }
        // Niveles reales para visualizador FFT / VU (Fase 6), también
        // en bypass: se mide el PCM que va a sonar.
        AudioLevels.capture(output.duplicate(), isFloat, channels)
    }

    override fun onFlush() {
        if (DspNative.available) DspNative.nativeReset()
    }

    override fun onReset() {
        scratch = null
        if (DspNative.available) DspNative.nativeReset()
    }
}

/** Estado rápido para el hilo de audio (evita leer prefs por buffer). */
object DspState {
    @Volatile
    var enabled: Boolean = false

    fun refresh(prefs: Prefs) {
        enabled = prefs.dspEnabled && prefs.eqEnabled && DspNative.available
        DspNative.apply(prefs)
    }
}

/**
 * Niveles reales del PCM de salida (Fase 6): pico, RMS y espectro FFT
 * de 1024 puntos agrupado en 24 bandas logarítmicas. Lo alimenta
 * DspAudioProcessor en el hilo de audio; la UI solo lee.
 */
object AudioLevels {
    @Volatile var peak: Float = 0f
    @Volatile var rms: Float = 0f
    @Volatile var sampleRate: Int = 44100
    @Volatile var bands: FloatArray = FloatArray(24)
    @Volatile var updatedAtMs: Long = 0L

    private val ring = FloatArray(1024)
    private var ringPos = 0
    private var sinceFft = 0

    fun capture(buffer: ByteBuffer, isFloat: Boolean, channels: Int) {
        val bytesPerSample = if (isFloat) 4 else 2
        val frameBytes = bytesPerSample * channels
        if (frameBytes <= 0) return
        val frames = buffer.remaining() / frameBytes
        if (frames <= 0) return
        buffer.order(ByteOrder.nativeOrder())
        var peakLocal = 0f
        var sumSq = 0.0
        // Muestreo con paso para no cargar el hilo de audio.
        val step = maxOf(1, frames / 1024)
        var f = 0
        while (f < frames) {
            var mono = 0f
            for (ch in 0 until channels) {
                val off = f * frameBytes + ch * bytesPerSample
                val v = if (isFloat) buffer.getFloat(off)
                else buffer.getShort(off) / 32768f
                mono += v / channels
            }
            peakLocal = maxOf(peakLocal, abs(mono))
            sumSq += (mono * mono).toDouble()
            ring[ringPos] = mono
            ringPos = (ringPos + 1) % ring.size
            f += step
        }
        val sampled = maxOf(1, frames / step)
        peak = peakLocal
        rms = sqrt(sumSq / sampled).toFloat()
        updatedAtMs = System.currentTimeMillis()
        sinceFft += sampled
        if (sinceFft >= 512) {
            sinceFft = 0
            bands = computeBands()
        }
    }

    private fun computeBands(): FloatArray {
        val n = ring.size
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (i in 0 until n) {
            // Ventana de Hann sobre el anillo en orden temporal
            val sample = ring[(ringPos + i) % n].toDouble()
            val window = 0.5 - 0.5 * cos(2.0 * Math.PI * i / (n - 1))
            re[i] = sample * window
        }
        // FFT iterativa radix-2
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * Math.PI / len
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cwr = 1.0; var cwi = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cwr - im[i + k + len / 2] * cwi
                    val vi = re[i + k + len / 2] * cwi + im[i + k + len / 2] * cwr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nwr = cwr * wr - cwi * wi
                    cwi = cwr * wi + cwi * wr; cwr = nwr
                }
                i += len
            }
            len = len shl 1
        }
        // 24 bandas logarítmicas 40 Hz – 16 kHz, normalizadas 0..1
        val out = FloatArray(24)
        val nyquist = sampleRate / 2.0
        for (band in 0 until 24) {
            val f0 = 40.0 * Math.pow(16000.0 / 40.0, band / 24.0)
            val f1 = 40.0 * Math.pow(16000.0 / 40.0, (band + 1) / 24.0)
            val b0 = (f0 / nyquist * (n / 2)).toInt().coerceIn(1, n / 2 - 1)
            val b1 = (f1 / nyquist * (n / 2)).toInt().coerceIn(b0 + 1, n / 2)
            var mag = 0.0
            for (bin in b0 until b1) {
                mag = maxOf(mag, sqrt(re[bin] * re[bin] + im[bin] * im[bin]) / (n / 4.0))
            }
            // Escala dB: -60 dB -> 0, 0 dB -> 1
            val db = if (mag > 1e-9) 20.0 * log10(mag) else -60.0
            out[band] = ((db + 60.0) / 60.0).coerceIn(0.0, 1.0).toFloat()
        }
        return out
    }
}
