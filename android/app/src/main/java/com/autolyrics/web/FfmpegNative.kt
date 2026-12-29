package com.autolyrics.web

/**
 * FFmpeg LGPL integrado (arm64-v8a) desde el release
 * ffmpeg-lgpl-n9.1-arm64-v8a de Avielolv/ffmpeg-android-build.
 * Las .so y headers los descarga Gradle (tarea fetchFfmpeg) al compilar;
 * no viven en el repo. Hoy verifica carga y decodificadores disponibles;
 * la reproducción sigue con ExoPlayer hasta conectar el renderer.
 */
object FfmpegNative {
    val available: Boolean = try {
        System.loadLibrary("avutil")
        System.loadLibrary("swresample")
        System.loadLibrary("avcodec")
        System.loadLibrary("ffmpeg_bridge")
        true
    } catch (e: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeVersions(): String
    private external fun nativeHasDecoder(name: String): Boolean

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

Esta app incluye las librerías libavcodec, libavutil y libswresample de
FFmpeg, compiladas sin componentes GPL ni nonfree (LGPLv3) en el proyecto
Avielolv/ffmpeg-android-build, release ffmpeg-lgpl-n9.1-arm64-v8a.

FFmpeg está bajo la GNU Lesser General Public License v3 o posterior.
Código fuente: https://github.com/FFmpeg/FFmpeg (tag n9.1) y scripts de
compilación: https://github.com/Avielolv/ffmpeg-android-build

Puedes reemplazar las librerías FFmpeg de la app por una versión modificada
compatible, como permite la LGPL.
"""
}
