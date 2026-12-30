package com.autolyrics.web

/**
 * FFmpeg LGPL integrado (arm64-v8a) desde el release
 * ffmpeg-lgpl-n9.1-arm64-v8a de Avielolv/ffmpeg-android-build.
 * Las .so y headers los descarga Gradle (tarea fetchFfmpeg) al compilar;
 * no viven en el repo. Fase 4: decodifica a WAV en caché los formatos
 * que Android no abre y ese WAV lo reproduce ExoPlayer (DSP incluido).
 */
object FfmpegNative {
    val available: Boolean = try {
        System.loadLibrary("avutil")
        System.loadLibrary("swresample")
        System.loadLibrary("avcodec")
        System.loadLibrary("avformat")
        System.loadLibrary("ffmpeg_bridge")
        true
    } catch (e: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeVersions(): String
    private external fun nativeHasDecoder(name: String): Boolean
    private external fun nativeDecodeToWav(inPath: String, outPath: String): String

    /** Extensiones que Android/ExoPlayer no suele abrir: van por FFmpeg. */
    val ffmpegExtensions = setOf("ape", "wv", "tta", "dsf", "dff", "shn", "tak", "mka")

    fun needsFfmpeg(path: String): Boolean =
        path.substringAfterLast('.', "").lowercase() in ffmpegExtensions

    /** Decodifica a WAV PCM16. Devuelve "OK ..." o el error. */
    fun decodeToWav(inPath: String, outPath: String): String =
        if (available) nativeDecodeToWav(inPath, outPath)
        else "FFmpeg no disponible en este dispositivo"

    fun versions(): String =
        if (available) nativeVersions()
        else "FFmpeg no disponible en este dispositivo (solo arm64-v8a)."

    /** Decodificadores de audio que esta compilación LGPL debería traer. */
    val audioDecoders = listOf(
        "mp3", "aac", "flac", "opus", "vorbis", "alac", "ape",
        "wavpack", "tta", "dsd_lsbf", "pcm_s16le", "ac3", "eac3", "dts",
    )

    fun supportedDecoders(): List<String> =
        if (available) audioDecoders.filter { nativeHasDecoder(it) } else emptyList()

    const val LICENSE_NOTICE = """
FFmpeg n9.1 (compilación LGPL para Android arm64-v8a)

Esta app incluye las librerías libavcodec, libavformat, libavutil y libswresample de
FFmpeg, compiladas sin componentes GPL ni nonfree (LGPLv3) en el proyecto
Avielolv/ffmpeg-android-build, release ffmpeg-lgpl-n9.1-arm64-v8a.

FFmpeg está bajo la GNU Lesser General Public License v3 o posterior.
Código fuente: https://github.com/FFmpeg/FFmpeg (tag n9.1) y scripts de
compilación: https://github.com/Avielolv/ffmpeg-android-build

Puedes reemplazar las librerías FFmpeg de la app por una versión modificada
compatible, como permite la LGPL.
"""
}
