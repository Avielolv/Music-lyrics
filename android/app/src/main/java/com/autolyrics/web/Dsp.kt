package com.autolyrics.web

import android.os.Process
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Motor DSP propio (Fase 3 Hi-Fi): cadena C++ vía JNI (dsp_engine.cpp)
 * integrada como AudioProcessor de Media3. Apagado = bypass total y se
 * vuelve a los efectos del sistema (AudioFx); encendido, AudioFx libera
 * los efectos del sistema para no duplicar procesamiento.
 *
 * Etapa 1 (audio sin cortes): queueInput no asigna memoria ni calcula
 * FFT; solo procesa in-place sobre el buffer directo de salida y deja
 * muestras mono en un anillo lock-free que un hilo de baja prioridad
 * convierte en bandas del visualizador a ~30 fps.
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

    /** Aplica las preferencias al motor nativo (hilo de UI). */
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
            val bands = AudioFx.bandInfo()  // cacheado: no crea Equalizer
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
            // V4: virtualizer heredado mapea a ancho estéreo en DSP (antes muerto).
            width = (prefs.dspWidth / 100f + prefs.virtualizer / 1000f * 0.6f).coerceIn(0f, 2f),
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
    private var frameBytes = 4
    // Scratch directo preasignado en onConfigure, solo por si el buffer
    // de salida de Media3 no fuera directo (se procesa por trozos, sin
    // asignar nunca en queueInput).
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
        frameBytes = (if (isFloat) 4 else 2) * channels
        if (scratch == null) {
            scratch = ByteBuffer.allocateDirect(64 * 1024)
                .order(ByteOrder.nativeOrder())
        }
        AudioLevels.sampleRate = sampleRate
        AudioLevels.ensureStarted()
        AudioDiagnostics.onConfigure(
            sampleRate,
            channels,
            if (isFloat) "PCM float" else "PCM 16-bit",
        )
        if (DspNative.available) {
            DspNative.nativeConfigure(sampleRate, channels)
            // Rediseñar coeficientes al nuevo sample rate (fuera del
            // bloque de audio; la publicación nativa es lock-free).
            DspState.reapplyLast()
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val startNs = System.nanoTime()
        val output = replaceOutputBuffer(remaining)
        output.put(inputBuffer)
        output.flip()
        if (DspNative.available && DspState.enabled) {
            if (output.isDirect) {
                // In-place sobre la salida: cero copias extra. La
                // posición es 0 tras flip(), que es lo que espera JNI.
                DspNative.nativeProcess(output, remaining, isFloat)
            } else {
                processViaScratch(output, remaining)
            }
        }
        // Visualizador: solo dejar muestras en el anillo lock-free.
        // La FFT corre en otro hilo; aquí no se asigna nada.
        AudioLevels.capture(output, isFloat, channels)
        AudioDiagnostics.onBlock(
            System.nanoTime() - startNs,
            remaining / frameBytes,
            remaining,
        )
    }

    private fun processViaScratch(output: ByteBuffer, remaining: Int) {
        val direct = scratch ?: return
        var offset = 0
        while (offset < remaining) {
            val chunk = minOf(direct.capacity(), remaining - offset)
            output.position(offset)
            output.limit(offset + chunk)
            direct.clear()
            direct.put(output)
            direct.flip()
            DspNative.nativeProcess(direct, chunk, isFloat)
            output.position(offset)
            output.limit(offset + chunk)
            output.put(direct)
            offset += chunk
        }
        output.position(0)
        output.limit(remaining)
    }

    override fun onFlush() {
        if (DspNative.available) DspNative.nativeReset()
    }

    override fun onReset() {
        // El scratch se conserva preasignado para la siguiente pista.
        if (DspNative.available) DspNative.nativeReset()
    }
}

/** Estado rápido para el hilo de audio (evita leer prefs por buffer). */
object DspState {
    @Volatile
    var enabled: Boolean = false

    @Volatile
    private var lastPrefs: Prefs? = null

    fun refresh(prefs: Prefs) {
        lastPrefs = prefs
        enabled = prefs.dspEnabled && prefs.eqEnabled && DspNative.available
        AudioDiagnostics.dspEnabled = enabled
        DspNative.apply(prefs)
    }

    /** Republica los últimos parámetros (p. ej. tras cambiar el sample rate). */
    fun reapplyLast() {
        lastPrefs?.let { DspNative.apply(it) }
    }
}

/**
 * Niveles reales del PCM de salida (Fase 6): pico, RMS y espectro FFT
 * de 1024 puntos agrupado en 24 bandas logarítmicas.
 *
 * Etapa 1: el hilo de audio solo escribe muestras mono en un anillo
 * lock-free (sin asignaciones); un hilo de baja prioridad calcula
 * pico/RMS/FFT a ~30 fps con buffers preasignados. La UI solo lee.
 */
object AudioLevels {
    @Volatile var peak: Float = 0f
    @Volatile var rms: Float = 0f
    @Volatile var sampleRate: Int = 44100
    @Volatile var bands: FloatArray = FloatArray(24)
    @Volatile var updatedAtMs: Long = 0L

    private const val RING_SIZE = 8192  // potencia de 2
    private const val RING_MASK = RING_SIZE - 1
    private const val FFT_SIZE = 1024
    private const val MAX_PER_BLOCK = 4096

    private val ring = FloatArray(RING_SIZE)
    private val writePos = AtomicLong(0)

    @Volatile
    private var threadStarted = false

    fun ensureStarted() {
        if (threadStarted) return
        synchronized(this) {
            if (threadStarted) return
            threadStarted = true
            Thread({ readerLoop() }, "audio-levels-fft").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY + 1
                start()
            }
        }
    }

    /**
     * Hilo de audio: mezcla a mono y escribe en el anillo. Sin
     * asignaciones, sin FFT, sin bloqueos. Lee con índices absolutos
     * para no mover la posición del buffer de salida.
     */
    fun capture(buffer: ByteBuffer, isFloat: Boolean, channels: Int) {
        val bytesPerSample = if (isFloat) 4 else 2
        val frameBytes = bytesPerSample * channels
        if (frameBytes <= 0) return
        val base = buffer.position()
        val frames = buffer.remaining() / frameBytes
        if (frames <= 0) return
        // Bloques enormes: basta el tramo final para el visualizador.
        val count = minOf(frames, MAX_PER_BLOCK)
        val startFrame = frames - count
        val reserve = writePos.getAndAdd(count.toLong())
        val invChannels = 1f / channels
        buffer.order(ByteOrder.nativeOrder())
        for (i in 0 until count) {
            val frameOffset = base + (startFrame + i) * frameBytes
            var mono = 0f
            for (ch in 0 until channels) {
                val off = frameOffset + ch * bytesPerSample
                mono += if (isFloat) buffer.getFloat(off)
                else buffer.getShort(off) / 32768f
            }
            ring[((reserve + i) and RING_MASK.toLong()).toInt()] = mono * invChannels
        }
    }

    // ---- Hilo lector de baja prioridad (~30 fps) ----

    private fun readerLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        val window = FloatArray(FFT_SIZE) {
            (0.5 - 0.5 * cos(2.0 * Math.PI * it / (FFT_SIZE - 1))).toFloat()
        }
        val re = FloatArray(FFT_SIZE)
        val im = FloatArray(FFT_SIZE)
        var bandsA = FloatArray(24)
        var bandsB = FloatArray(24)
        val bin0 = IntArray(24)
        val bin1 = IntArray(24)
        var binsSampleRate = 0
        var lastSeen = 0L
        while (true) {
            try {
                Thread.sleep(33)
            } catch (_: InterruptedException) {
                return
            }
            val pos = writePos.get()
            if (pos == lastSeen || pos < FFT_SIZE) continue
            lastSeen = pos
            val sr = sampleRate
            if (sr != binsSampleRate) {
                binsSampleRate = sr
                val nyquist = sr / 2.0
                for (band in 0 until 24) {
                    val f0 = 40.0 * Math.pow(16000.0 / 40.0, band / 24.0)
                    val f1 = 40.0 * Math.pow(16000.0 / 40.0, (band + 1) / 24.0)
                    bin0[band] = (f0 / nyquist * (FFT_SIZE / 2)).toInt()
                        .coerceIn(1, FFT_SIZE / 2 - 1)
                    bin1[band] = (f1 / nyquist * (FFT_SIZE / 2)).toInt()
                        .coerceIn(bin0[band] + 1, FFT_SIZE / 2)
                }
            }
            var peakLocal = 0f
            var sumSq = 0f
            val start = pos - FFT_SIZE
            for (i in 0 until FFT_SIZE) {
                val sample = ring[((start + i) and RING_MASK.toLong()).toInt()]
                peakLocal = maxOf(peakLocal, abs(sample))
                sumSq += sample * sample
                re[i] = sample * window[i]
                im[i] = 0f
            }
            peak = peakLocal
            rms = sqrt(sumSq / FFT_SIZE)
            computeBands(re, im, bin0, bin1, bandsB)
            // Doble buffer: publicar el recién calculado y reutilizar el
            // anterior como destino del siguiente cálculo.
            val previous = bandsA
            bandsA = bandsB
            bandsB = previous
            bands = bandsA
            updatedAtMs = System.currentTimeMillis()
        }
    }

    /** FFT iterativa radix-2 en float, sobre buffers preasignados. */
    private fun computeBands(
        re: FloatArray,
        im: FloatArray,
        bin0: IntArray,
        bin1: IntArray,
        out: FloatArray,
    ) {
        val n = FFT_SIZE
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
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cwr = 1f
                var cwi = 0f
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
        // 24 bandas logarítmicas 40 Hz – 16 kHz, normalizadas 0..1.
        // Escala dB: -60 dB -> 0, 0 dB -> 1.
        for (band in 0 until 24) {
            var mag = 0f
            for (bin in bin0[band] until bin1[band]) {
                mag = maxOf(mag, sqrt(re[bin] * re[bin] + im[bin] * im[bin]) / (n / 4f))
            }
            val db = if (mag > 1e-9f) 20.0 * log10(mag.toDouble()) else -60.0
            out[band] = ((db + 60.0) / 60.0).coerceIn(0.0, 1.0).toFloat()
        }
    }
}
