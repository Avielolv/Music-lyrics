// Puente JNI mínimo hacia FFmpeg LGPL: verifica que las librerías cargan
// y qué decodificadores de audio trae esta compilación. La decodificación
// en reproducción sigue en ExoPlayer por ahora; el siguiente paso es el
// renderer de Media3 (media3-ffmpeg-decoder) o transcodificación offline,
// que necesitan además libavformat sin la dependencia de libzmq.
#include <jni.h>
#include <string>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/avutil.h>
#include <libswresample/swresample.h>
}

static std::string versionString(unsigned v) {
    return std::to_string(AV_VERSION_MAJOR(v)) + "." +
           std::to_string(AV_VERSION_MINOR(v)) + "." +
           std::to_string(AV_VERSION_MICRO(v));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_autolyrics_web_FfmpegNative_nativeVersions(JNIEnv* env, jobject) {
    std::string s = "FFmpeg " + std::string(av_version_info()) +
                    "\nlibavcodec " + versionString(avcodec_version()) +
                    "\nlibavutil " + versionString(avutil_version()) +
                    "\nlibswresample " + versionString(swresample_version()) +
                    "\nLicencia: " + std::string(avcodec_license());
    return env->NewStringUTF(s.c_str());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_autolyrics_web_FfmpegNative_nativeHasDecoder(JNIEnv* env, jobject, jstring name) {
    const char* chars = env->GetStringUTFChars(name, nullptr);
    const AVCodec* codec = avcodec_find_decoder_by_name(chars);
    env->ReleaseStringUTFChars(name, chars);
    return codec != nullptr ? JNI_TRUE : JNI_FALSE;
}
