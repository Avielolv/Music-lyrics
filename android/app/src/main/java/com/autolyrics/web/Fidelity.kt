package com.autolyrics.web

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Panel de fidelidad de reproducción estilo Poweramp, con datos reales.
 *
 * El motor de Poweramp es propietario; esto no lo copia. Lo que muestra es
 * la cadena real de esta app: fuente (MediaExtractor), salida del
 * dispositivo (AudioManager/AudioDeviceInfo), si Android resamplea,
 * efectos activos y el motor FFmpeg LGPL cargado. Lo que Android no
 * expone se marca "No disponible", nunca se inventa. No se afirma
 * hi-res si la salida está resampleando.
 *
 * ExoPlayer no fuerza sample rate: decodifica a la tasa de la fuente y
 * el mezclador de Android convierte a la tasa nativa de salida si difiere.
 * Evitar ese resampling (salida bit-perfect) requiere APIs del fabricante
 * o USB DAC con UAC, fuera del alcance de una app normal.
 */

data class FidelityInfo(
    val rows: List<Pair<String, String>>,
    val verdict: String,
)

private fun mimeLabel(mime: String?): String = when (mime) {
    null -> "No disponible"
    "audio/mpeg" -> "MP3"
    "audio/mp4a-latm" -> "AAC"
    "audio/flac" -> "FLAC"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/alac" -> "ALAC"
    "audio/x-ape" -> "APE"
    "audio/x-wavpack" -> "WavPack"
    "audio/x-tta" -> "TTA"
    "audio/x-dsd" -> "DSD"
    "audio/ac3" -> "AC-3"
    "audio/eac3" -> "E-AC-3"
    "audio/vnd.dts" -> "DTS"
    "audio/raw", "audio/x-wav" -> "PCM/WAV"
    else -> mime.removePrefix("audio/")
}

private fun deviceLabel(type: Int): String = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Altavoz del teléfono"
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Auricular de llamada"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Audífonos con cable"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Audífonos con cable y micrófono"
    AudioDeviceInfo.TYPE_USB_HEADSET -> "Audífonos USB"
    AudioDeviceInfo.TYPE_USB_DEVICE -> "Dispositivo USB (DAC)"
    AudioDeviceInfo.TYPE_USB_ACCESSORY -> "Accesorio USB"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO (llamada)"
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE Audio"
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    AudioDeviceInfo.TYPE_LINE_ANALOG -> "Salida analógica"
    AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Salida digital"
    else -> "Tipo $type"
}

private fun encodingLabel(enc: Int): String = when (enc) {
    AudioFormat.ENCODING_PCM_16BIT -> "PCM 16 bits"
    AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24 bits"
    AudioFormat.ENCODING_PCM_32BIT -> "PCM 32 bits"
    AudioFormat.ENCODING_PCM_FLOAT -> "PCM float"
    else -> "codificación $enc"
}

/** Códec Bluetooth activo si Android lo expone (puede requerir permiso). */
private fun bluetoothCodec(context: Context): String {
    return try {
        val manager = context.getSystemService(BluetoothManager::class.java)
            ?: return "No disponible"
        val adapter = manager.adapter ?: return "No disponible"
        var result = "No disponible (Android no lo expuso)"
        val latch = java.util.concurrent.CountDownLatch(1)
        val ok = adapter.getProfileProxy(
            context,
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    try {
                        val a2dp = proxy as BluetoothA2dp
                        val device = a2dp.connectedDevices.firstOrNull()
                        // getCodecStatus es API oculta (@hide): no existe en el
                        // SDK público y rompe compileDebugKotlin (corrida #19).
                        // Se intenta por reflexión y, si Android no lo expone a
                        // la app, queda "No disponible", sin inventar el códec.
                        val status = device?.let { dev ->
                            try {
                                a2dp.javaClass
                                    .getMethod("getCodecStatus", android.bluetooth.BluetoothDevice::class.java)
                                    .invoke(a2dp, dev)
                            } catch (_: Exception) {
                                null
                            }
                        }
                        val config = status?.let { st ->
                            try {
                                st.javaClass.getMethod("getCodecConfig").invoke(st)
                            } catch (_: Exception) {
                                null
                            }
                        }
                        if (config != null) {
                            fun intProp(method: String): Int = try {
                                (config.javaClass.getMethod(method).invoke(config) as? Int) ?: -1
                            } catch (_: Exception) {
                                -1
                            }
                            val codecType = intProp("getCodecType")
                            val sampleRate = intProp("getSampleRate")
                            val bitsPerSample = intProp("getBitsPerSample")
                            val name = when (codecType) {
                                BluetoothCodecConfig.SOURCE_CODEC_TYPE_SBC -> "SBC"
                                BluetoothCodecConfig.SOURCE_CODEC_TYPE_AAC -> "AAC"
                                BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX -> "aptX"
                                BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX_HD -> "aptX HD"
                                BluetoothCodecConfig.SOURCE_CODEC_TYPE_LDAC -> "LDAC"
                                BluetoothCodecConfig.SOURCE_CODEC_TYPE_LC3 -> "LC3"
                                else -> "códec $codecType"
                            }
                            val rate = when (sampleRate) {
                                BluetoothCodecConfig.SAMPLE_RATE_44100 -> "44.1 kHz"
                                BluetoothCodecConfig.SAMPLE_RATE_48000 -> "48 kHz"
                                BluetoothCodecConfig.SAMPLE_RATE_88200 -> "88.2 kHz"
                                BluetoothCodecConfig.SAMPLE_RATE_96000 -> "96 kHz"
                                BluetoothCodecConfig.SAMPLE_RATE_176400 -> "176.4 kHz"
                                BluetoothCodecConfig.SAMPLE_RATE_192000 -> "192 kHz"
                                else -> "tasa no expuesta"
                            }
                            val bits = when (bitsPerSample) {
                                BluetoothCodecConfig.BITS_PER_SAMPLE_16 -> "16 bits"
                                BluetoothCodecConfig.BITS_PER_SAMPLE_24 -> "24 bits"
                                BluetoothCodecConfig.BITS_PER_SAMPLE_32 -> "32 bits"
                                else -> "bits no expuestos"
                            }
                            result = "$name · $rate · $bits"
                        }
                    } catch (_: SecurityException) {
                        result = "No disponible (sin permiso Bluetooth)"
                    } catch (_: Exception) {
                    } finally {
                        try { adapter.closeProfileProxy(BluetoothProfile.A2DP, proxy) } catch (_: Exception) {}
                        latch.countDown()
                    }
                }
                override fun onServiceDisconnected(profile: Int) { latch.countDown() }
            },
            BluetoothProfile.A2DP,
        )
        if (!ok) return "No disponible"
        latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
        result
    } catch (_: Exception) {
        "No disponible"
    }
}

fun probeFidelity(context: Context, song: Song, prefs: Prefs): FidelityInfo {
    val rows = mutableListOf<Pair<String, String>>()

    // ── Fuente ───────────────────────────────────────────────────────────
    var srcRate = 0
    var srcChannels = 0
    var srcMime: String? = null
    var srcBitrate = 0
    try {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, song.uri, null)
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mime.startsWith("audio/")) continue
            srcMime = mime
            if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            }
            if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }
            if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                srcBitrate = format.getInteger(MediaFormat.KEY_BIT_RATE)
            }
            break
        }
        extractor.release()
    } catch (_: Exception) {
    }
    if (srcBitrate == 0) {
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, song.uri)
            srcBitrate = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull() ?: 0
            retriever.release()
        } catch (_: Exception) {
        }
    }

    val lossless = srcMime in setOf(
        "audio/flac", "audio/alac", "audio/x-ape", "audio/x-wavpack",
        "audio/x-tta", "audio/raw", "audio/x-wav", "audio/x-dsd",
    )
    rows += "Pista" to "${song.title} — ${song.artist}"
    rows += "Formato / códec" to
        (mimeLabel(srcMime) + if (lossless) " (sin pérdida)" else " (con pérdida)")
    rows += "Sample rate de la fuente" to
        if (srcRate > 0) "$srcRate Hz" else "No disponible"
    // Android no expone el bit depth de la fuente comprimida de forma
    // fiable; solo PCM crudo lo declara en el contenedor.
    rows += "Bit depth de la fuente" to
        "No disponible (Android no lo expone para este formato)"
    rows += "Bitrate" to
        if (srcBitrate > 0) "${srcBitrate / 1000} kbps" else "No disponible"
    rows += "Canales" to when (srcChannels) {
        1 -> "Mono"
        2 -> "Estéreo"
        0 -> "No disponible"
        else -> "$srcChannels canales"
    }

    // ── Salida ───────────────────────────────────────────────────────────
    val audioManager = context.getSystemService(AudioManager::class.java)
    val nativeRate = audioManager
        ?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 0
    val nativeFrames = audioManager
        ?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 0

    val outputs = try {
        audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList().orEmpty()
    } catch (_: Exception) {
        emptyList()
    }
    // Ruta probable: la primera salida externa; si no, el altavoz.
    val route = outputs.firstOrNull {
        it.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER &&
            it.type != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
    } ?: outputs.firstOrNull()

    rows += "Salida actual (probable)" to
        (route?.let { deviceLabel(it.type) } ?: "No disponible")
    route?.let { device ->
        if (device.sampleRates.isNotEmpty()) {
            rows += "Sample rates que acepta la salida" to
                device.sampleRates.joinToString(", ") { "$it Hz" }
        }
        if (device.channelCounts.isNotEmpty()) {
            rows += "Canales de la salida" to
                device.channelCounts.joinToString(", ")
        }
        if (device.encodings.isNotEmpty()) {
            rows += "Formatos PCM de la salida" to
                device.encodings.joinToString(", ") { encodingLabel(it) }
        }
        if (device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
            rows += "Códec Bluetooth" to bluetoothCodec(context)
        }
    }
    rows += "Sample rate nativo de salida" to
        if (nativeRate > 0) "$nativeRate Hz" else "No disponible"
    rows += "Buffer de salida" to
        if (nativeFrames > 0) "$nativeFrames frames" else "No disponible"

    // ── Resampling ───────────────────────────────────────────────────────
    val resampling = srcRate > 0 && nativeRate > 0 && srcRate != nativeRate
    rows += "Resampling" to when {
        srcRate == 0 || nativeRate == 0 ->
            "No se puede determinar (falta un dato)"
        resampling ->
            "Sí: $srcRate Hz → $nativeRate Hz en el mezclador de Android"
        else -> "No: la fuente ya va a la tasa nativa de salida"
    }

    // ── Procesamiento ────────────────────────────────────────────────────
    rows += "Motor de reproducción" to
        "ExoPlayer (Media3), sin forzar sample rate"
    rows += "Sesión de audio / efectos" to if (prefs.eqEnabled) {
        val bands = prefs.eqBandsMb.joinToString(", ") { "${it / 100.0} dB" }
        "EQ activo (${prefs.eqPreset}${if (bands.isNotBlank()) ": $bands" else ""}), " +
            "graves ${prefs.bassBoost}/1000, espacial ${prefs.virtualizer}/1000, " +
            "preamp ${prefs.loudnessMb / 100.0} dB"
    } else {
        "Efectos desactivados (salida sin ecualizar)"
    }
    rows += "Motor FFmpeg LGPL" to if (FfmpegNative.available) {
        val decoders = FfmpegNative.supportedDecoders()
        "Cargado · ${decoders.size} decodificadores de audio " +
            "(${decoders.joinToString(", ")})"
    } else {
        "No cargado en este dispositivo (solo arm64-v8a)"
    }

    val verdict = when {
        srcRate == 0 || nativeRate == 0 ->
            "No se puede dictaminar la fidelidad: Android no expuso " +
                "la tasa de la fuente o la de salida."
        resampling && lossless ->
            "Fuente sin pérdida, pero Android resamplea a $nativeRate Hz: " +
                "no es salida bit-perfect ni hi-res real en esta ruta."
        resampling ->
            "Android resamplea de $srcRate a $nativeRate Hz. " +
                "Es lo normal en Android sin DAC USB dedicado."
        lossless ->
            "Sin resampling y fuente sin pérdida: la cadena conserva " +
                "la tasa original en esta salida."
        else ->
            "Sin resampling; la limitación es el formato con pérdida " +
                "de la fuente."
    }
    return FidelityInfo(rows, verdict)
}

@Composable
fun FidelityDialog(song: Song, prefs: Prefs, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var info by remember(song.id) { mutableStateOf<FidelityInfo?>(null) }
    LaunchedEffect(song.id, prefs) {
        info = withContext(Dispatchers.IO) { probeFidelity(context, song, prefs) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Fidelidad de reproducción") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val current = info
                if (current == null) {
                    Text("Midiendo la cadena de salida…")
                } else {
                    current.rows.forEach { (label, value) ->
                        Column {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(value, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(
                        current.verdict,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "El motor de Poweramp es propietario; este panel " +
                            "muestra la fidelidad real de esta app con las " +
                            "APIs de Android. Lo que el sistema no expone " +
                            "se marca como no disponible.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
    )
}
