package com.autolyrics.web

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioManager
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Diagnóstico de audio (Etapa 1): números para verificar los cortes en
 * vez de impresiones. Lo alimenta DspAudioProcessor en el hilo de audio
 * con escrituras volátiles (sin asignaciones ni bloqueos); la pantalla
 * solo lee.
 *
 * Underruns: Media3 no expone el AudioTrack, así que su contador de
 * underruns no es accesible desde la app. Como sustituto honesto se
 * cuentan los bloques cuyo procesamiento tardó más que la duración del
 * propio bloque (presupuesto de tiempo real): si eso pasa, el corte es
 * casi seguro.
 */
object AudioDiagnostics {
    @Volatile var sampleRate: Int = 0
    @Volatile var channels: Int = 0
    @Volatile var encoding: String = "-"
    @Volatile var dspEnabled: Boolean = false

    @Volatile var blocks: Long = 0
    @Volatile var totalFrames: Long = 0
    @Volatile var totalNs: Long = 0
    @Volatile var maxNs: Long = 0
    @Volatile var lastNs: Long = 0
    @Volatile var lastBlockFrames: Int = 0
    @Volatile var lastBlockBytes: Int = 0

    /** Bloques que excedieron su presupuesto: cortes probables. */
    @Volatile var overBudgetBlocks: Long = 0

    fun onConfigure(sampleRate: Int, channels: Int, encoding: String) {
        this.sampleRate = sampleRate
        this.channels = channels
        this.encoding = encoding
    }

    fun onBlock(ns: Long, frames: Int, bytes: Int) {
        blocks++
        totalFrames += frames
        totalNs += ns
        lastNs = ns
        if (ns > maxNs) maxNs = ns
        lastBlockFrames = frames
        lastBlockBytes = bytes
        val sr = sampleRate
        if (sr > 0 && frames > 0 && ns > frames * 1_000_000_000L / sr) {
            overBudgetBlocks++
        }
    }

    fun reset() {
        blocks = 0
        totalFrames = 0
        totalNs = 0
        maxNs = 0
        lastNs = 0
        overBudgetBlocks = 0
    }

    private fun fmt(value: Double, decimals: Int = 2): String =
        String.format(Locale.US, "%.${decimals}f", value)

    fun report(context: Context, prefs: Prefs): String {
        val sr = sampleRate
        val avgMs = if (blocks > 0) totalNs / 1e6 / blocks else 0.0
        val maxMs = maxNs / 1e6
        val lastMs = lastNs / 1e6
        val blockMs = if (sr > 0) lastBlockFrames * 1000.0 / sr else 0.0
        val audioSec = if (sr > 0) totalFrames.toDouble() / sr else 0.0
        val cpuPct = if (audioSec > 0) (totalNs / 1e9) / audioSec * 100.0 else 0.0
        val audioManager =
            context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val outRate = audioManager
            ?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) ?: "-"
        val outFrames = audioManager
            ?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER) ?: "-"
        val effects = buildString {
            append(if (dspEnabled) "DSP propio C++ activo" else "DSP propio apagado")
            append("; efectos del sistema: ").append(AudioFx.status)
            if (prefs.dspEnabled) {
                append("; EQ ").append(if (prefs.eqParametric) "paramétrico" else "gráfico")
                append(", preamp ").append(fmt(prefs.dspPreampMb / 100.0, 1)).append(" dB")
                append(", graves ").append(fmt(prefs.dspBassMb / 100.0, 1)).append(" dB")
                append(", agudos ").append(fmt(prefs.dspTrebleMb / 100.0, 1)).append(" dB")
                append(", ancho ").append(prefs.dspWidth).append("%")
                append(", crossfeed ").append(prefs.dspCrossfeed).append("%")
                append(", compresor ").append(prefs.dspCompressor).append("%")
                append(", limitador ").append(if (prefs.dspLimiter) "sí" else "no")
                append(", normalizar ").append(if (prefs.dspNormalize) "sí" else "no")
                append(", FIR ").append(
                    if (prefs.dspFirEnabled) "${prefs.dspFirCutoffKhz} kHz" else "no",
                )
            } else if (prefs.eqEnabled) {
                append("; preset ").append(prefs.eqPreset)
                append(", bass boost ").append(prefs.bassBoost)
                append(", virtualizer ").append(prefs.virtualizer)
                append(", loudness ").append(prefs.loudnessMb).append(" mB")
            }
            append("; crossfade ").append(prefs.crossfadeSec).append(" s")
        }
        return """
            Music-lyrics — diagnóstico de audio (Etapa 1)
            Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            Formato: $sr Hz, $channels canales, $encoding
            Salida del sistema: $outRate Hz, $outFrames frames/buffer
            Último bloque: $lastBlockFrames frames ($lastBlockBytes bytes, ${fmt(blockMs)} ms de audio)
            Bloques procesados: $blocks (${fmt(audioSec, 1)} s de audio)
            Tiempo por bloque: medio ${fmt(avgMs, 3)} ms, máx ${fmt(maxMs, 3)} ms, último ${fmt(lastMs, 3)} ms
            CPU del procesador de audio: ${fmt(cpuPct, 1)}% del tiempo real
            Cortes probables (bloque > presupuesto): $overBudgetBlocks
            Underruns de AudioTrack: no accesible (Media3 no lo expone)
            Efectos: $effects
        """.trimIndent()
    }
}

@Composable
fun AudioDiagnosticsDialog(prefs: Prefs, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            tick++
        }
    }
    // Leer tick fuerza el refresco de los valores volátiles.
    val refreshTick = tick
    if (refreshTick < 0) return
    val report = AudioDiagnostics.report(context, prefs)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Diagnóstico de audio") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Reproduce música y mira los números: si el tiempo " +
                        "máximo por bloque se acerca a la duración del " +
                        "bloque, o suben los cortes probables, ahí está " +
                        "el problema. Reinicia los contadores antes de " +
                        "cada prueba (sin efectos / EQ / todo / cambio " +
                        "de canción / Bluetooth / pantalla apagada).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(report, style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = {
                        AudioDiagnostics.reset()
                        copied = false
                    }) { Text("Reiniciar contadores") }
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(
                            Context.CLIPBOARD_SERVICE,
                        ) as? ClipboardManager
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("diagnóstico de audio", report),
                        )
                        copied = true
                    }) { Text(if (copied) "Reporte copiado" else "Copiar reporte") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
    )
}
