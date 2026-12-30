// Motor DSP propio de Music-lyrics (Fase 3 Hi-Fi).
// Cadena PCM float en tiempo real, código propio sin dependencias:
// preamp -> EQ gráfico/paramétrico (biquads peaking RBJ) -> shelves
// graves/agudos -> balance -> stereo width (mid/side) -> crossfeed ->
// compresor suave -> normalización por RMS objetivo -> limitador
// anti-clipping (techo + tanh suave). Se activa desde un AudioProcessor
// de Media3; apagado = bypass total en Kotlin.
#include <jni.h>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <vector>
#include <algorithm>

namespace {

struct Biquad {
    double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
    double x1[2] = {0, 0}, x2[2] = {0, 0}, y1[2] = {0, 0}, y2[2] = {0, 0};
    void resetState() { x1[0]=x1[1]=x2[0]=x2[1]=y1[0]=y1[1]=y2[0]=y2[1]=0; }
    inline double process(double x, int ch) {
        double y = b0 * x + b1 * x1[ch] + b2 * x2[ch] - a1 * y1[ch] - a2 * y2[ch];
        x2[ch] = x1[ch]; x1[ch] = x;
        y2[ch] = y1[ch]; y1[ch] = y;
        return y;
    }
    void peaking(double fs, double f, double gainDb, double q) {
        f = std::clamp(f, 20.0, fs * 0.45);
        double A = std::pow(10.0, gainDb / 40.0);
        double w = 2.0 * M_PI * f / fs;
        double alpha = std::sin(w) / (2.0 * std::max(0.1, q));
        double cw = std::cos(w);
        double a0 = 1.0 + alpha / A;
        b0 = (1.0 + alpha * A) / a0;
        b1 = (-2.0 * cw) / a0;
        b2 = (1.0 - alpha * A) / a0;
        a1 = (-2.0 * cw) / a0;
        a2 = (1.0 - alpha / A) / a0;
    }
    void shelf(double fs, double f, double gainDb, bool low) {
        f = std::clamp(f, 20.0, fs * 0.45);
        double A = std::pow(10.0, gainDb / 40.0);
        double w = 2.0 * M_PI * f / fs;
        double cw = std::cos(w), sw = std::sin(w);
        double alpha = sw / 2.0 * std::sqrt(2.0);
        double sqA = std::sqrt(A);
        double a0, a1v, a2v;
        if (low) {
            b0 = A * ((A + 1) - (A - 1) * cw + 2 * sqA * alpha);
            b1 = 2 * A * ((A - 1) - (A + 1) * cw);
            b2 = A * ((A + 1) - (A - 1) * cw - 2 * sqA * alpha);
            a0 = (A + 1) + (A - 1) * cw + 2 * sqA * alpha;
            a1v = -2 * ((A - 1) + (A + 1) * cw);
            a2v = (A + 1) + (A - 1) * cw - 2 * sqA * alpha;
        } else {
            b0 = A * ((A + 1) + (A - 1) * cw + 2 * sqA * alpha);
            b1 = -2 * A * ((A - 1) + (A + 1) * cw);
            b2 = A * ((A + 1) + (A - 1) * cw - 2 * sqA * alpha);
            a0 = (A + 1) - (A - 1) * cw + 2 * sqA * alpha;
            a1v = 2 * ((A - 1) - (A + 1) * cw);
            a2v = (A + 1) - (A - 1) * cw - 2 * sqA * alpha;
        }
        b0 /= a0; b1 /= a0; b2 /= a0; a1 = a1v / a0; a2 = a2v / a0;
    }
};

struct Engine {
    std::mutex mutex;
    int sampleRate = 48000;
    int channels = 2;
    bool enabled = false;
    double preampDb = 0;
    std::vector<Biquad> eq;          // gráfico o paramétrico según modo
    Biquad bassShelf, trebleShelf;
    double balance = 0;              // -1..1
    double width = 1.0;              // 0..2 (1 = normal)
    double crossfeed = 0;            // 0..1
    double compAmount = 0;           // 0..1
    double headroomDb = 0;           // auto-preamp negativo anti-saturación
    bool limiter = true;
    bool normalize = false;
    // Fase 8: FIR paso bajo de fase lineal (63 coeficientes, ventana
    // de Hamming, sinc ventaneada, ganancia DC normalizada a 1).
    bool firEnabled = false;
    double firCutoffHz = 16000;
    static constexpr int FIR_TAPS = 63;
    double firTaps[FIR_TAPS] = {};
    double firDelay[2][FIR_TAPS] = {};
    int firPos = 0;
    void designFir() {
        double fc = std::clamp(firCutoffHz, 1000.0, sampleRate * 0.45);
        double norm = 2.0 * fc / sampleRate;
        double sum = 0;
        for (int i = 0; i < FIR_TAPS; i++) {
            int m = i - (FIR_TAPS - 1) / 2;
            double sinc = (m == 0) ? norm : std::sin(M_PI * norm * m) / (M_PI * m);
            double win = 0.54 - 0.46 * std::cos(2.0 * M_PI * i / (FIR_TAPS - 1));
            firTaps[i] = sinc * win;
            sum += firTaps[i];
        }
        if (sum != 0) for (double &t : firTaps) t /= sum;
    }
    inline double firProcess(double x, int ch) {
        firDelay[ch][firPos] = x;
        double y = 0;
        for (int i = 0; i < FIR_TAPS; i++) {
            int idx = firPos - i;
            if (idx < 0) idx += FIR_TAPS;
            y += firTaps[i] * firDelay[ch][idx];
        }
        return y;
    }
    // Estado dinámico
    double compEnv = 0;
    double normGain = 1.0;
    double crossState[2] = {0, 0};

    void resetState() {
        for (auto &b : eq) b.resetState();
        bassShelf.resetState(); trebleShelf.resetState();
        compEnv = 0; normGain = 1.0; crossState[0] = crossState[1] = 0;
        std::memset(firDelay, 0, sizeof(firDelay)); firPos = 0;
    }
};

Engine g;

inline double softClip(double x) {
    // Limitador transparente: lineal hasta -0.3 dBFS (0.966); solo los
    // picos que pasarían de ahí se suavizan hacia 1.0. Antes recortaba
    // desde 0.9 y eso se escuchaba como saturación constante.
    const double ceil = 0.966;
    double ax = std::abs(x);
    if (ax <= ceil) return x;
    double y = ceil + (1.0 - ceil) * std::tanh((ax - ceil) / (1.0 - ceil));
    return x < 0 ? -y : y;
}

void processFrames(float *data, int frames) {
    std::lock_guard<std::mutex> lock(g.mutex);
    if (!g.enabled) return;
    const int ch = g.channels;
    const double preamp = std::pow(10.0, (g.preampDb + g.headroomDb) / 20.0);
    const double balL = g.balance > 0 ? 1.0 - g.balance : 1.0;
    const double balR = g.balance < 0 ? 1.0 + g.balance : 1.0;
    // Compresor: umbral -18 dB, ratio según cantidad (1:1 a 4:1)
    const double threshold = 0.126;
    const double ratio = 1.0 + g.compAmount * 3.0;
    const double attack = std::exp(-1.0 / (0.005 * g.sampleRate));
    const double release = std::exp(-1.0 / (0.120 * g.sampleRate));
    // Crossfeed: paso bajo ~700 Hz del canal contrario
    const double cfCoef = 1.0 - std::exp(-2.0 * M_PI * 700.0 / g.sampleRate);
    double blockRms = 0;

    for (int i = 0; i < frames; i++) {
        double s[2] = {data[i * ch] * preamp, ch > 1 ? data[i * ch + 1] * preamp : 0};
        for (auto &b : g.eq) { s[0] = b.process(s[0], 0); if (ch > 1) s[1] = b.process(s[1], 1); }
        s[0] = g.bassShelf.process(s[0], 0);
        s[0] = g.trebleShelf.process(s[0], 0);
        if (ch > 1) {
            s[1] = g.bassShelf.process(s[1], 1);
            s[1] = g.trebleShelf.process(s[1], 1);
        }
        if (g.firEnabled) {
            s[0] = g.firProcess(s[0], 0);
            if (ch > 1) s[1] = g.firProcess(s[1], 1);
            g.firPos = (g.firPos + 1) % Engine::FIR_TAPS;
        }
        if (ch > 1) {
            // Stereo width mid/side
            double mid = (s[0] + s[1]) * 0.5;
            double side = (s[0] - s[1]) * 0.5 * g.width;
            // Compensar el boost de picos al ensanchar (width>1).
            double wComp = g.width > 1.0 ? 1.0 / (0.5 + 0.5 * g.width) : 1.0;
            s[0] = (mid + side) * wComp;
            s[1] = (mid - side) * wComp;
            // Crossfeed
            if (g.crossfeed > 0) {
                g.crossState[0] += cfCoef * (s[1] - g.crossState[0]);
                g.crossState[1] += cfCoef * (s[0] - g.crossState[1]);
                double k = g.crossfeed * 0.35;
                double cComp = 1.0 / (1.0 + k * 0.5);
                double l = (s[0] + k * g.crossState[0]) * cComp;
                double r = (s[1] + k * g.crossState[1]) * cComp;
                s[0] = l; s[1] = r;
            }
            s[0] *= balL; s[1] *= balR;
        }
        // Compresor suave (envolvente del pico mayor)
        if (g.compAmount > 0) {
            double peak = std::max(std::abs(s[0]), ch > 1 ? std::abs(s[1]) : 0.0);
            double coef = peak > g.compEnv ? attack : release;
            g.compEnv = coef * g.compEnv + (1 - coef) * peak;
            if (g.compEnv > threshold) {
                double over = g.compEnv / threshold;
                double gain = std::pow(over, (1.0 / ratio) - 1.0);
                s[0] *= gain; if (ch > 1) s[1] *= gain;
            }
        }
        if (g.normalize) {
            blockRms += s[0] * s[0] + (ch > 1 ? s[1] * s[1] : 0);
            s[0] *= g.normGain; if (ch > 1) s[1] *= g.normGain;
        }
        if (g.limiter) {
            s[0] = softClip(s[0]);
            if (ch > 1) s[1] = softClip(s[1]);
        } else {
            s[0] = std::clamp(s[0], -1.0, 1.0);
            if (ch > 1) s[1] = std::clamp(s[1], -1.0, 1.0);
        }
        data[i * ch] = (float)s[0];
        if (ch > 1) data[i * ch + 1] = (float)s[1];
    }
    if (g.normalize && frames > 0) {
        // Normalización conservadora: objetivo -18 dBFS RMS y máximo
        // +3 dB de subida (antes +12 dB empujaba todo al limitador).
        double rms = std::sqrt(blockRms / (frames * ch));
        if (rms > 1e-5) {
            double target = std::clamp(0.126 / rms, 0.5, 1.41);
            g.normGain += (target - g.normGain) * 0.01;
        }
    }
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_autolyrics_web_DspNative_nativeConfigure(JNIEnv *, jobject, jint sampleRate, jint channels) {
    std::lock_guard<std::mutex> lock(g.mutex);
    g.sampleRate = sampleRate > 0 ? sampleRate : 48000;
    g.channels = channels == 1 ? 1 : 2;
    g.resetState();
}

JNIEXPORT void JNICALL
Java_com_autolyrics_web_DspNative_nativeSetParams(
        JNIEnv *env, jobject, jboolean enabled, jfloat preampDb,
        jfloatArray eqFreqs, jfloatArray eqGainsDb, jfloatArray eqQs,
        jfloat bassDb, jfloat trebleDb, jfloat balance, jfloat width,
        jfloat crossfeed, jfloat compAmount, jboolean limiter, jboolean normalize,
        jboolean firEnabled, jfloat firCutoffHz) {
    std::lock_guard<std::mutex> lock(g.mutex);
    g.enabled = enabled;
    g.preampDb = preampDb;
    g.balance = std::clamp((double)balance, -1.0, 1.0);
    g.width = std::clamp((double)width, 0.0, 2.0);
    g.crossfeed = std::clamp((double)crossfeed, 0.0, 1.0);
    g.compAmount = std::clamp((double)compAmount, 0.0, 1.0);
    g.limiter = limiter;
    g.normalize = normalize;
    g.firEnabled = firEnabled;
    g.firCutoffHz = firCutoffHz;
    g.designFir();
    jsize n = eqFreqs ? env->GetArrayLength(eqFreqs) : 0;
    std::vector<float> freqs(n), gains(n), qs(n, 1.0f);
    if (n > 0) {
        env->GetFloatArrayRegion(eqFreqs, 0, n, freqs.data());
        env->GetFloatArrayRegion(eqGainsDb, 0, n, gains.data());
        if (eqQs) env->GetFloatArrayRegion(eqQs, 0, n, qs.data());
    }
    // Conservar estado si el número de bandas no cambia (sin clics).
    if ((int)g.eq.size() != n) g.eq.assign(n, Biquad());
    for (int i = 0; i < n; i++) {
        g.eq[i].peaking(g.sampleRate, freqs[i], gains[i], qs[i]);
    }
    g.bassShelf.shelf(g.sampleRate, 120.0, bassDb, true);
    g.trebleShelf.shelf(g.sampleRate, 8000.0, trebleDb, false);
    // Gain staging (auto-preamp estilo Poweramp): bajar la entrada lo
    // que el EQ/shelves van a subir, para que los picos no saturen.
    // Sin boost neto al activar con preset: el volumen se recupera con
    // el preamp manual si el usuario lo pide.
    double maxEq = 0;
    for (int i = 0; i < n; i++) maxEq = std::max(maxEq, (double)gains[i]);
    double boost = maxEq + std::max(0.0, (double)bassDb) * 0.7
                 + std::max(0.0, (double)trebleDb) * 0.7;
    g.headroomDb = -std::clamp(boost, 0.0, 18.0);
}

JNIEXPORT void JNICALL
Java_com_autolyrics_web_DspNative_nativeProcess(
        JNIEnv *env, jobject, jobject buffer, jint bytes, jboolean isFloat) {
    void *addr = env->GetDirectBufferAddress(buffer);
    if (!addr || bytes <= 0) return;
    int ch = g.channels;
    if (isFloat) {
        int frames = bytes / (4 * ch);
        processFrames((float *)addr, frames);
    } else {
        // PCM16: convertir a float, procesar y volver, en bloques.
        int16_t *pcm = (int16_t *)addr;
        int frames = bytes / (2 * ch);
        const int BLOCK = 4096;
        std::vector<float> tmp(BLOCK * 2);
        for (int done = 0; done < frames; done += BLOCK) {
            int count = std::min(BLOCK, frames - done);
            for (int i = 0; i < count * ch; i++) tmp[i] = pcm[done * ch + i] / 32768.0f;
            processFrames(tmp.data(), count);
            for (int i = 0; i < count * ch; i++) {
                double v = std::clamp((double)tmp[i], -1.0, 1.0);
                pcm[done * ch + i] = (int16_t)std::lround(v * 32767.0);
            }
        }
    }
}

JNIEXPORT void JNICALL
Java_com_autolyrics_web_DspNative_nativeReset(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g.mutex);
    g.resetState();
}

}  // extern "C"
