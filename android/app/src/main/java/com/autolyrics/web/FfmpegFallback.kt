package com.autolyrics.web

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fase 4: reproducción de formatos que Android no abre (APE, WavPack,
 * TTA, DSD...). FFmpeg decodifica el archivo a un WAV PCM16 en caché y
 * ese WAV lo reproduce ExoPlayer, así el DSP propio, los efectos y la
 * notificación siguen funcionando igual. El WAV se reutiliza mientras el
 * archivo original no cambie (id + tamaño + fecha).
 */
object FfmpegFallback {

    suspend fun decode(context: Context, song: Song): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val src = File(song.path)
                require(src.exists()) { "Archivo no encontrado: ${song.path}" }
                val dir = File(context.cacheDir, "ffmpeg-wav").apply { mkdirs() }
                val out = File(
                    dir,
                    "${song.id}-${src.length()}-${src.lastModified()}.wav",
                )
                if (!out.exists() || out.length() <= 44) {
                    val tmp = File(dir, out.name + ".tmp")
                    try {
                        val msg = FfmpegNative.decodeToWav(src.absolutePath, tmp.absolutePath)
                        check(msg.startsWith("OK")) { msg }
                        check(tmp.length() > 44) { "WAV decodificado vacío" }
                        if (out.exists()) out.delete()
                        check(tmp.renameTo(out)) { "No se pudo guardar el WAV decodificado" }
                    } finally {
                        // V4: sin temporales huérfanos tras error/cancelación.
                        if (tmp.exists()) tmp.delete()
                    }
                }
                // Poda de caché: máximo ~20 WAV, borra los más viejos.
                dir.listFiles { f -> f.extension == "wav" }
                    ?.sortedByDescending { it.lastModified() }
                    ?.drop(20)?.forEach { it.delete() }
                Uri.fromFile(out)
            }
        }
}
