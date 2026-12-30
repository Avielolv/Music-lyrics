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

// ── Fase 4: decodificación real a WAV PCM16 ─────────────────────────────
// Para formatos que ExoPlayer/Android no abre (APE, WavPack, TTA, DSD...)
// se decodifica el archivo completo a un WAV en caché y ese WAV lo
// reproduce ExoPlayer, así el DSP propio y los efectos siguen aplicando.
// Requiere libavformat sin libzmq (release LGPL recompilado).
#include <cstdio>
#include <cstdint>
#include <cstring>
extern "C" {
#include <libavformat/avformat.h>
#include <libavutil/channel_layout.h>
#include <libavutil/opt.h>
}

static void put32(FILE* f, uint32_t v) { fwrite(&v, 4, 1, f); }
static void put16(FILE* f, uint16_t v) { fwrite(&v, 2, 1, f); }

extern "C" JNIEXPORT jstring JNICALL
Java_com_autolyrics_web_FfmpegNative_nativeDecodeToWav(JNIEnv* env, jobject,
                                                       jstring inPath, jstring outPath) {
    const char* in = env->GetStringUTFChars(inPath, nullptr);
    const char* out = env->GetStringUTFChars(outPath, nullptr);
    std::string result;
    AVFormatContext* fmt = nullptr;
    AVCodecContext* dec = nullptr;
    SwrContext* swr = nullptr;
    AVPacket* pkt = nullptr;
    AVFrame* frame = nullptr;
    FILE* wav = nullptr;
    auto fail = [&](const char* msg) { result = msg; };

    if (avformat_open_input(&fmt, in, nullptr, nullptr) < 0) fail("No se pudo abrir el archivo con FFmpeg");
    else if (avformat_find_stream_info(fmt, nullptr) < 0) fail("FFmpeg no reconoció el formato");
    else {
        int streamIdx = av_find_best_stream(fmt, AVMEDIA_TYPE_AUDIO, -1, -1, nullptr, 0);
        if (streamIdx < 0) fail("Sin pista de audio");
        else {
            AVStream* st = fmt->streams[streamIdx];
            const AVCodec* codec = avcodec_find_decoder(st->codecpar->codec_id);
            if (!codec) fail("Decodificador no disponible en esta compilación");
            else {
                dec = avcodec_alloc_context3(codec);
                avcodec_parameters_to_context(dec, st->codecpar);
                if (avcodec_open2(dec, codec, nullptr) < 0) fail("No se pudo abrir el decodificador");
                else {
                    int outRate = dec->sample_rate > 0 ? dec->sample_rate : 48000;
                    if (outRate > 192000) outRate = 192000; // DSD -> PCM
                    AVChannelLayout outLayout;
                    av_channel_layout_default(&outLayout, 2);
                    if (swr_alloc_set_opts2(&swr, &outLayout, AV_SAMPLE_FMT_S16, outRate,
                                            &dec->ch_layout, dec->sample_fmt,
                                            dec->sample_rate, 0, nullptr) < 0 ||
                        swr_init(swr) < 0) {
                        fail("No se pudo preparar la conversión PCM");
                    } else {
                        wav = fopen(out, "wb");
                        if (!wav) fail("No se pudo crear el WAV en caché");
                        else {
                            // Cabecera WAV provisional; se corrige al final.
                            fwrite("RIFF", 1, 4, wav); put32(wav, 0);
                            fwrite("WAVEfmt ", 1, 8, wav); put32(wav, 16);
                            put16(wav, 1); put16(wav, 2);
                            put32(wav, (uint32_t)outRate);
                            put32(wav, (uint32_t)outRate * 4);
                            put16(wav, 4); put16(wav, 16);
                            fwrite("data", 1, 4, wav); put32(wav, 0);
                            pkt = av_packet_alloc();
                            frame = av_frame_alloc();
                            uint64_t dataBytes = 0;
                            auto drain = [&](bool flush) -> bool {
                                while (true) {
                                    int r = avcodec_receive_frame(dec, frame);
                                    if (r == AVERROR(EAGAIN) || r == AVERROR_EOF) return true;
                                    if (r < 0) return false;
                                    int maxOut = swr_get_out_samples(swr, frame->nb_samples);
                                    uint8_t* buf = nullptr;
                                    av_samples_alloc(&buf, nullptr, 2, maxOut, AV_SAMPLE_FMT_S16, 0);
                                    int got = swr_convert(swr, &buf, maxOut,
                                                          (const uint8_t**)frame->data,
                                                          frame->nb_samples);
                                    if (got > 0) {
                                        fwrite(buf, 1, (size_t)got * 4, wav);
                                        dataBytes += (uint64_t)got * 4;
                                    }
                                    av_freep(&buf);
                                    av_frame_unref(frame);
                                    if (!flush && got <= 0) return true;
                                }
                            };
                            bool ok = true;
                            while (av_read_frame(fmt, pkt) >= 0) {
                                if (pkt->stream_index == streamIdx) {
                                    if (avcodec_send_packet(dec, pkt) == 0) ok = drain(false);
                                }
                                av_packet_unref(pkt);
                                if (!ok) break;
                            }
                            if (ok) { avcodec_send_packet(dec, nullptr); ok = drain(true); }
                            if (!ok || dataBytes == 0) fail("La decodificación no produjo audio");
                            else {
                                fseek(wav, 4, SEEK_SET); put32(wav, (uint32_t)(36 + dataBytes));
                                fseek(wav, 40, SEEK_SET); put32(wav, (uint32_t)dataBytes);
                                result = std::string("OK ") + codec->name + " " +
                                         std::to_string(outRate) + " Hz";
                            }
                        }
                    }
                    av_channel_layout_uninit(&outLayout);
                }
            }
        }
    }
    if (wav) fclose(wav);
    if (frame) av_frame_free(&frame);
    if (pkt) av_packet_free(&pkt);
    if (swr) swr_free(&swr);
    if (dec) avcodec_free_context(&dec);
    if (fmt) avformat_close_input(&fmt);
    env->ReleaseStringUTFChars(inPath, in);
    env->ReleaseStringUTFChars(outPath, out);
    return env->NewStringUTF(result.c_str());
}
