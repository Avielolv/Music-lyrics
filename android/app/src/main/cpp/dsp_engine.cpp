// Motor DSP propio de Music-lyrics (Fase 3 Hi-Fi; Etapa 1 sin cortes).
// Cadena PCM float en tiempo real, código propio sin dependencias:
// preamp -> EQ gráfico/paramétrico (biquads peaking RBJ) -> shelves
// graves/agudos -> balance -> stereo width (mid/side) -> crossfeed ->
// compresor suave -> normalización por RMS objetivo -> limitador
// anti-clipping (techo + curva suave). Se activa desde un AudioProcessor
// de Media3; apagado = bypass total en Kotlin.
//
// Etapa 1 (audio sin cortes):
// - Parámetros lock-free: la UI diseña coeficientes en su hilo y publica
//   en un buffer atómico; el hilo de audio nunca espera un mutex de la
//   UI. Se usan 3 buffers (no 2): con doble buffer, arrastrar un slider
//   publica varias veces dentro de un mismo bloque y la segunda
//   publicación sobrescribiría el buffer que el audio aún está leyendo.
//   El tercer buffer + marca "en uso" (hazard pointer) lo evita sin
//   bloquear a nadie.
// - Cadena completa en float (antes double), sin pow/tanh por muestra:
//   compresor con ganancia por sub-bloque de 32 muestras y limitador con
//   aproximación racional.
// - Cero malloc/copias en tiempo real: scratch PCM16 estático
//   preasignado, sin std::vector por llamada.
// - Suavizado: al cambiar parámetros, coeficientes y ganancias se
//   interpolan con rampa de 15 ms (sin chasquidos). Apagar el DSP es
//   bypass inmediato, sin rampa.
#include <jni.h>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <algorithm>

namespace {

constexpr int MAX_EQ = 32;      // bandas EQ máximas (gráfico o paramétrico)
constexpr int FIR_TAPS = 63;
constexpr int PCM_BLOCK = 4096; // frames por bloque de conversión PCM16

struct Coeffs {
    float b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;  // identidad por defecto
};

// Parámetros ya diseñados, listos para el hilo de audio. POD de tamaño
// fijo: publicar es escribir el buffer libre y cambiar un atómico.
struct Params {
    bool enabled = false;
    int eqCount = 0;
    Coeffs eq[MAX_EQ];
    Coeffs bass, treble;
    float preampLin = 1.0f;   // incluye headroom anti-saturación
    float balL = 1.0f, balR = 1.0f;
    float width = 1.0f;       // 0..2 (1 = normal)
    float crossfeed = 0.0f;   // 0..1
    float compAmount = 0.0f;  // 0..1
    bool limiter = true;
    bool normalize = false;
    bool firEnabled = false;
    float firTaps[FIR_TAPS] = {};
    uint64_t seq = 0;
};

// Entradas crudas tal como llegan de la UI; solo las toca el hilo
// escritor (bajo gWriterMutex, que el audio nunca toma).
struct RawInputs {
    bool enabled = false;
    float preampDb = 0;
    int eqCount = 0;
    float freqs[MAX_EQ] = {};
    float gainsDb[MAX_EQ] = {};
    float qs[MAX_EQ] = {};
    float bassDb = 0, trebleDb = 0;
    float balance = 0, width = 1.0f, crossfeed = 0, compAmount = 0;
    bool limiter = true, normalize = false;
    bool firEnabled = false;
    float firCutoffHz = 16000;
};

Params gBuffers[3];
std::atomic<int> gActive{0};       // buffer publicado vigente
std::atomic<int> gInUse{-1};       // buffer que el audio está leyendo
std::atomic<uint64_t> gSeq{0};
std::atomic<bool> gEnabledMirror{false};  // bypass rápido sin adquirir
std::atomic<int> gSampleRate{48000};
std::atomic<int> gChannels{2};
std::atomic<bool> gResetRequested{false};
std::atomic<bool> gProcessing{false};     // un solo bloque a la vez

std::mutex gWriterMutex;  // solo entre escritores (UI), nunca el audio
RawInputs gRaw;
bool gHasRaw = false;

// Scratch de conversión PCM16: estático, cero malloc en tiempo real.
float gScratch[PCM_BLOCK * 2];

// ---- Diseño de coeficientes (hilo escritor, doble precisión) ----

Coeffs designPeaking(double fs, double f, double gainDb, double q) {
    f = std::clamp(f, 20.0, fs * 0.45);
    double A = std::pow(10.0, gainDb / 40.0);
    double w = 2.0 * M_PI * f / fs;
    double alpha = std::sin(w) / (2.0 * std::max(0.1, q));
    double cw = std::cos(w);
    double a0 = 1.0 + alpha / A;
    Coeffs c;
    c.b0 = (float)((1.0 + alpha * A) / a0);
    c.b1 = (float)((-2.0 * cw) / a0);
    c.b2 = (float)((1.0 - alpha * A) / a0);
    c.a1 = (float)((-2.0 * cw) / a0);
    c.a2 = (float)((1.0 - alpha / A) / a0);
    return c;
}

Coeffs designShelf(double fs, double f, double gainDb, bool low) {
    f = std::clamp(f, 20.0, fs * 0.45);
    double A = std::pow(10.0, gainDb / 40.0);
    double w = 2.0 * M_PI * f / fs;
    double cw = std::cos(w), sw = std::sin(w);
    double alpha = sw / 2.0 * std::sqrt(2.0);
    double sqA = std::sqrt(A);
    double b0, b1, b2, a0, a1, a2;
    if (low) {
        b0 = A * ((A + 1) - (A - 1) * cw + 2 * sqA * alpha);
        b1 = 2 * A * ((A - 1) - (A + 1) * cw);
        b2 = A * ((A + 1) - (A - 1) * cw - 2 * sqA * alpha);
        a0 = (A + 1) + (A - 1) * cw + 2 * sqA * alpha;
        a1 = -2 * ((A - 1) + (A + 1) * cw);
        a2 = (A + 1) + (A - 1) * cw - 2 * sqA * alpha;
    } else {
        b0 = A * ((A + 1) + (A - 1) * cw + 2 * sqA * alpha);
        b1 = -2 * A * ((A - 1) + (A + 1) * cw);
        b2 = A * ((A + 1) + (A - 1) * cw - 2 * sqA * alpha);
        a0 = (A + 1) - (A - 1) * cw + 2 * sqA * alpha;
        a1 = 2 * ((A - 1) - (A + 1) * cw);
        a2 = (A + 1) - (A - 1) * cw - 2 * sqA * alpha;
    }
    Coeffs c;
    c.b0 = (float)(b0 / a0); c.b1 = (float)(b1 / a0); c.b2 = (float)(b2 / a0);
    c.a1 = (float)(a1 / a0); c.a2 = (float)(a2 / a0);
    return c;
}

void designFir(double fs, double cutoffHz, float *taps) {
    // FIR paso bajo de fase lineal (63 coeficientes, ventana de Hamming,
    // sinc ventaneada, ganancia DC normalizada a 1). Fase 8.
    double fc = std::clamp(cutoffHz, 1000.0, fs * 0.45);
    double norm = 2.0 * fc / fs;
    double tmp[FIR_TAPS];
    double sum = 0;
    for (int i = 0; i < FIR_TAPS; i++) {
        int m = i - (FIR_TAPS - 1) / 2;
        double sinc = (m == 0) ? norm : std::sin(M_PI * norm * m) / (M_PI * m);
        double win = 0.54 - 0.46 * std::cos(2.0 * M_PI * i / (FIR_TAPS - 1));
        tmp[i] = sinc * win;
        sum += tmp[i];
    }
    if (sum == 0) sum = 1;
    for (int i = 0; i < FIR_TAPS; i++) taps[i] = (float)(tmp[i] / sum);
}

// Publica gRaw en el buffer libre. Requiere gWriterMutex. El hilo de
// audio no participa: solo verá el nuevo índice atómico.
void publishLocked() {
    int active = gActive.load();
    int inUse = gInUse.load();
    int idx = 0;
    while (idx == active || idx == inUse) idx++;  // siempre hay uno libre
    Params &p = gBuffers[idx];
    const double fs = gSampleRate.load();
    p.enabled = gRaw.enabled;
    p.eqCount = gRaw.eqCount;
    for (int i = 0; i < MAX_EQ; i++) {
        p.eq[i] = (i < gRaw.eqCount)
            ? designPeaking(fs, gRaw.freqs[i], gRaw.gainsDb[i], gRaw.qs[i])
            : Coeffs();  // identidad: bandas que desaparecen se apagan suaves
    }
    p.bass = designShelf(fs, 120.0, gRaw.bassDb, true);
    p.treble = designShelf(fs, 8000.0, gRaw.trebleDb, false);
    // Gain staging (auto-preamp estilo Poweramp): bajar la entrada lo
    // que el EQ/shelves van a subir, para que los picos no saturen.
    double maxEq = 0;
    for (int i = 0; i < gRaw.eqCount; i++)
        maxEq = std::max(maxEq, (double)gRaw.gainsDb[i]);
    double boost = maxEq + std::max(0.0, (double)gRaw.bassDb) * 0.7
                 + std::max(0.0, (double)gRaw.trebleDb) * 0.7;
    double headroomDb = -std::clamp(boost, 0.0, 18.0);
    p.preampLin = (float)std::pow(10.0, (gRaw.preampDb + headroomDb) / 20.0);
    double balance = std::clamp((double)gRaw.balance, -1.0, 1.0);
    p.balL = (float)(balance > 0 ? 1.0 - balance : 1.0);
    p.balR = (float)(balance < 0 ? 1.0 + balance : 1.0);
    p.width = std::clamp(gRaw.width, 0.0f, 2.0f);
    p.crossfeed = std::clamp(gRaw.crossfeed, 0.0f, 1.0f);
    p.compAmount = std::clamp(gRaw.compAmount, 0.0f, 1.0f);
    p.limiter = gRaw.limiter;
    p.normalize = gRaw.normalize;
    p.firEnabled = gRaw.firEnabled;
    designFir(fs, gRaw.firCutoffHz, p.firTaps);
    p.seq = gSeq.fetch_add(1) + 1;
    gEnabledMirror.store(p.enabled);
    gActive.store(idx);  // publicación atómica: el audio lo toma al bloque
}

// ---- Estado del hilo de audio (solo lo toca quien procesa) ----

struct AudioState {
    // Coeficientes vigentes (interpolados) y de inicio de rampa.
    Coeffs curEq[MAX_EQ], startEq[MAX_EQ];
    Coeffs curBass, startBass, curTreble, startTreble;
    float curFirTaps[FIR_TAPS] = {}, startFirTaps[FIR_TAPS] = {};
    float curPreamp = 1, startPreamp = 1;
    float curBalL = 1, startBalL = 1, curBalR = 1, startBalR = 1;
    float curWidth = 1, startWidth = 1;
    float curCrossfeed = 0, startCrossfeed = 0;
    float curComp = 0, startComp = 0;
    float curFirMix = 0, startFirMix = 0;
    int eqCount = 0;
    int rampRemaining = 0, rampTotal = 1;
    uint64_t seenSeq = 0;
    bool wasEnabled = false;
    // Estado de filtros (DF2 transpuesta) y dinámica.
    float eqS1[MAX_EQ][2] = {}, eqS2[MAX_EQ][2] = {};
    float bassS1[2] = {}, bassS2[2] = {}, trebleS1[2] = {}, trebleS2[2] = {};
    float firDelay[2][FIR_TAPS] = {};
    int firPos = 0;
    float compEnv = 0, compGain = 1;
    float normGain = 1;
    float crossState[2] = {0, 0};

    void resetFilters() {
        std::memset(eqS1, 0, sizeof(eqS1));
        std::memset(eqS2, 0, sizeof(eqS2));
        std::memset(bassS1, 0, sizeof(bassS1));
        std::memset(bassS2, 0, sizeof(bassS2));
        std::memset(trebleS1, 0, sizeof(trebleS1));
        std::memset(trebleS2, 0, sizeof(trebleS2));
        std::memset(firDelay, 0, sizeof(firDelay));
        firPos = 0;
        compEnv = 0; compGain = 1; normGain = 1;
        crossState[0] = crossState[1] = 0;
    }

    void snapTo(const Params &p) {
        eqCount = p.eqCount;
        for (int i = 0; i < MAX_EQ; i++) curEq[i] = startEq[i] = p.eq[i];
        curBass = startBass = p.bass;
        curTreble = startTreble = p.treble;
        std::memcpy(curFirTaps, p.firTaps, sizeof(curFirTaps));
        std::memcpy(startFirTaps, p.firTaps, sizeof(startFirTaps));
        curPreamp = startPreamp = p.preampLin;
        curBalL = startBalL = p.balL;
        curBalR = startBalR = p.balR;
        curWidth = startWidth = p.width;
        curCrossfeed = startCrossfeed = p.crossfeed;
        curComp = startComp = p.compAmount;
        curFirMix = startFirMix = p.firEnabled ? 1.0f : 0.0f;
        rampRemaining = 0;
    }

    void beginRamp(const Params &p, int sampleRate) {
        // La rampa parte de los valores interpolados actuales.
        for (int i = 0; i < MAX_EQ; i++) startEq[i] = curEq[i];
        startBass = curBass; startTreble = curTreble;
        std::memcpy(startFirTaps, curFirTaps, sizeof(startFirTaps));
        startPreamp = curPreamp;
        startBalL = curBalL; startBalR = curBalR;
        startWidth = curWidth;
        startCrossfeed = curCrossfeed;
        startComp = curComp;
        startFirMix = curFirMix;
        eqCount = std::max(eqCount, p.eqCount);
        rampTotal = std::max(1, sampleRate * 15 / 1000);  // 15 ms
        rampRemaining = rampTotal;
    }

    // Avanza la interpolación una muestra hacia el objetivo.
    void rampStep(const Params &p) {
        float t = 1.0f - (float)(rampRemaining - 1) / (float)rampTotal;
        auto lerp = [t](float a, float b) { return a + (b - a) * t; };
        auto lerpCoeffs = [&](Coeffs &cur, const Coeffs &from, const Coeffs &to) {
            cur.b0 = lerp(from.b0, to.b0); cur.b1 = lerp(from.b1, to.b1);
            cur.b2 = lerp(from.b2, to.b2); cur.a1 = lerp(from.a1, to.a1);
            cur.a2 = lerp(from.a2, to.a2);
        };
        for (int i = 0; i < eqCount; i++) lerpCoeffs(curEq[i], startEq[i], p.eq[i]);
        lerpCoeffs(curBass, startBass, p.bass);
        lerpCoeffs(curTreble, startTreble, p.treble);
        for (int i = 0; i < FIR_TAPS; i++)
            curFirTaps[i] = lerp(startFirTaps[i], p.firTaps[i]);
        curPreamp = lerp(startPreamp, p.preampLin);
        curBalL = lerp(startBalL, p.balL);
        curBalR = lerp(startBalR, p.balR);
        curWidth = lerp(startWidth, p.width);
        curCrossfeed = lerp(startCrossfeed, p.crossfeed);
        curComp = lerp(startComp, p.compAmount);
        curFirMix = lerp(startFirMix, p.firEnabled ? 1.0f : 0.0f);
        rampRemaining--;
    }
};

AudioState gAudio;

inline float biquad(const Coeffs &c, float x, float &s1, float &s2) {
    float y = c.b0 * x + s1;
    s1 = c.b1 * x - c.a1 * y + s2;
    s2 = c.b2 * x - c.a2 * y;
    return y;
}

inline float softClip(float x) {
    // Limitador transparente: lineal hasta -0.3 dBFS (0.966); solo los
    // picos que pasarían de ahí se suavizan hacia 1.0 con una curva
    // racional (misma pendiente en el codo, sin tanh por muestra).
    const float ceil = 0.966f;
    float ax = std::abs(x);
    if (ax <= ceil) return x;
    float u = (ax - ceil) / (1.0f - ceil);
    float y = ceil + (1.0f - ceil) * (u / (1.0f + u));
    return x < 0 ? -y : y;
}

// Adquiere el buffer publicado marcándolo en uso (hazard pointer): el
// escritor nunca sobrescribe el buffer que el audio está leyendo.
const Params &acquireParams() {
    while (true) {
        int idx = gActive.load();
        gInUse.store(idx);
        if (gActive.load() == idx) return gBuffers[idx];
    }
}

// Un solo bloque a la vez protege el estado y el scratch; si el
// crossfade trae un segundo reproductor procesando a la vez, se espera
// un instante y si no se puede, ese bloque pasa en bypass (sin
// bloquear ni cortar). La UI nunca participa en esta contienda.
bool tryAcquireProcessing() {
    bool expected = false;
    int spins = 0;
    while (!gProcessing.compare_exchange_weak(expected, true)) {
        expected = false;
        if (++spins > 4000) return false;
    }
    return true;
}

// Requiere tryAcquireProcessing() tomado.
void processFrames(float *data, int frames) {

    const Params &p = acquireParams();
    const int ch = gChannels.load(std::memory_order_relaxed);
    const int sampleRate = gSampleRate.load(std::memory_order_relaxed);
    AudioState &st = gAudio;

    if (gResetRequested.exchange(false)) {
        st.resetFilters();
        st.snapTo(p);
        st.seenSeq = p.seq;
        st.wasEnabled = p.enabled;
    } else if (p.seq != st.seenSeq) {
        st.seenSeq = p.seq;
        if (!p.enabled) {
            st.wasEnabled = false;
            return;  // bypass inmediato al apagar
        }
        if (!st.wasEnabled) st.snapTo(p);       // encender sin barrido
        else st.beginRamp(p, sampleRate);       // ajustar con rampa 15 ms
        st.wasEnabled = true;
    }
    if (!p.enabled) { st.wasEnabled = false; return; }

    // Compresor: umbral -18 dB, ratio según cantidad (1:1 a 4:1).
    const float threshold = 0.126f;
    const float attack = std::exp(-1.0f / (0.005f * sampleRate));
    const float release = std::exp(-1.0f / (0.120f * sampleRate));
    // Crossfeed: paso bajo ~700 Hz del canal contrario.
    const float cfCoef = 1.0f - std::exp(-2.0f * (float)M_PI * 700.0f / sampleRate);
    float blockRms = 0;

    constexpr int SUB = 32;  // ganancia del compresor por sub-bloque
    for (int base = 0; base < frames; base += SUB) {
        int count = std::min(SUB, frames - base);
        // Constantes del sub-bloque desde los valores suavizados.
        float ratio = 1.0f + st.curComp * 3.0f;
        float compTarget = 1.0f;
        if (st.curComp > 0 && st.compEnv > threshold) {
            float over = st.compEnv / threshold;
            compTarget = std::pow(over, (1.0f / ratio) - 1.0f);
        }
        float compStep = (compTarget - st.compGain) / count;
        float wComp = st.curWidth > 1.0f ? 1.0f / (0.5f + 0.5f * st.curWidth) : 1.0f;
        float cfK = st.curCrossfeed * 0.35f;
        float cfComp = 1.0f / (1.0f + cfK * 0.5f);
        bool runFir = st.curFirMix > 0.001f || p.firEnabled;

        for (int i = base; i < base + count; i++) {
            if (st.rampRemaining > 0) st.rampStep(p);
            float s0 = data[i * ch] * st.curPreamp + 1e-18f;
            float s1 = ch > 1 ? data[i * ch + 1] * st.curPreamp + 1e-18f : 0.0f;
            for (int b = 0; b < st.eqCount; b++) {
                s0 = biquad(st.curEq[b], s0, st.eqS1[b][0], st.eqS2[b][0]);
                if (ch > 1) s1 = biquad(st.curEq[b], s1, st.eqS1[b][1], st.eqS2[b][1]);
            }
            s0 = biquad(st.curBass, s0, st.bassS1[0], st.bassS2[0]);
            s0 = biquad(st.curTreble, s0, st.trebleS1[0], st.trebleS2[0]);
            if (ch > 1) {
                s1 = biquad(st.curBass, s1, st.bassS1[1], st.bassS2[1]);
                s1 = biquad(st.curTreble, s1, st.trebleS1[1], st.trebleS2[1]);
            }
            if (runFir) {
                st.firDelay[0][st.firPos] = s0;
                if (ch > 1) st.firDelay[1][st.firPos] = s1;
                float f0 = 0, f1 = 0;
                for (int t = 0; t < FIR_TAPS; t++) {
                    int idx = st.firPos - t;
                    if (idx < 0) idx += FIR_TAPS;
                    f0 += st.curFirTaps[t] * st.firDelay[0][idx];
                    if (ch > 1) f1 += st.curFirTaps[t] * st.firDelay[1][idx];
                }
                float mix = st.curFirMix;
                s0 = s0 * (1.0f - mix) + f0 * mix;
                if (ch > 1) s1 = s1 * (1.0f - mix) + f1 * mix;
                st.firPos = (st.firPos + 1) % FIR_TAPS;
            }
            if (ch > 1) {
                // Stereo width mid/side (compensando el boost al ensanchar).
                float mid = (s0 + s1) * 0.5f;
                float side = (s0 - s1) * 0.5f * st.curWidth;
                s0 = (mid + side) * wComp;
                s1 = (mid - side) * wComp;
                if (st.curCrossfeed > 0) {
                    st.crossState[0] += cfCoef * (s1 - st.crossState[0]);
                    st.crossState[1] += cfCoef * (s0 - st.crossState[1]);
                    float l = (s0 + cfK * st.crossState[0]) * cfComp;
                    float r = (s1 + cfK * st.crossState[1]) * cfComp;
                    s0 = l; s1 = r;
                }
                s0 *= st.curBalL;
                s1 *= st.curBalR;
            }
            // Envolvente del compresor por muestra (barata); la ganancia
            // se calcula una vez por sub-bloque y se interpola.
            if (st.curComp > 0) {
                float peak = std::max(std::abs(s0), ch > 1 ? std::abs(s1) : 0.0f);
                float coef = peak > st.compEnv ? attack : release;
                st.compEnv = coef * st.compEnv + (1.0f - coef) * peak;
            }
            st.compGain += compStep;
            s0 *= st.compGain;
            if (ch > 1) s1 *= st.compGain;
            if (p.normalize) {
                blockRms += s0 * s0 + (ch > 1 ? s1 * s1 : 0.0f);
                s0 *= st.normGain;
                if (ch > 1) s1 *= st.normGain;
            }
            if (p.limiter) {
                s0 = softClip(s0);
                if (ch > 1) s1 = softClip(s1);
            } else {
                s0 = std::clamp(s0, -1.0f, 1.0f);
                if (ch > 1) s1 = std::clamp(s1, -1.0f, 1.0f);
            }
            data[i * ch] = s0;
            if (ch > 1) data[i * ch + 1] = s1;
        }
    }
    if (p.normalize && frames > 0) {
        // Normalización conservadora: objetivo -18 dBFS RMS y máximo
        // +3 dB de subida (antes +12 dB empujaba todo al limitador).
        float rms = std::sqrt(blockRms / (frames * ch));
        if (rms > 1e-5f) {
            float target = std::clamp(0.126f / rms, 0.5f, 1.41f);
            st.normGain += (target - st.normGain) * 0.01f;
        }
    }
    // Terminada la rampa, soltar las bandas que ya son identidad.
    if (st.rampRemaining == 0) st.eqCount = p.eqCount;
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_autolyrics_web_DspNative_nativeConfigure(JNIEnv *, jobject, jint sampleRate, jint channels) {
    // Solo atómicos: puede llamarse desde el hilo de reproducción y no
    // debe esperar a la UI. Kotlin republica parámetros tras configurar
    // para rediseñar coeficientes al nuevo sample rate.
    gSampleRate.store(sampleRate > 0 ? sampleRate : 48000);
    gChannels.store(channels == 1 ? 1 : 2);
    gResetRequested.store(true);
}

JNIEXPORT void JNICALL
Java_com_autolyrics_web_DspNative_nativeSetParams(
        JNIEnv *env, jobject, jboolean enabled, jfloat preampDb,
        jfloatArray eqFreqs, jfloatArray eqGainsDb, jfloatArray eqQs,
        jfloat bassDb, jfloat trebleDb, jfloat balance, jfloat width,
        jfloat crossfeed, jfloat compAmount, jboolean limiter, jboolean normalize,
        jboolean firEnabled, jfloat firCutoffHz) {
    std::lock_guard<std::mutex> lock(gWriterMutex);  // solo escritores
    gRaw.enabled = enabled;
    gRaw.preampDb = preampDb;
    gRaw.bassDb = bassDb;
    gRaw.trebleDb = trebleDb;
    gRaw.balance = balance;
    gRaw.width = width;
    gRaw.crossfeed = crossfeed;
    gRaw.compAmount = compAmount;
    gRaw.limiter = limiter;
    gRaw.normalize = normalize;
    gRaw.firEnabled = firEnabled;
    gRaw.firCutoffHz = firCutoffHz;
    jsize nFreq = eqFreqs ? env->GetArrayLength(eqFreqs) : 0;
    jsize nGain = eqGainsDb ? env->GetArrayLength(eqGainsDb) : 0;
    jsize n = std::min<jsize>({nFreq, nGain, MAX_EQ});
    gRaw.eqCount = (int)n;
    for (int i = 0; i < MAX_EQ; i++) gRaw.qs[i] = 1.0f;
    if (n > 0) {
        env->GetFloatArrayRegion(eqFreqs, 0, n, gRaw.freqs);
        env->GetFloatArrayRegion(eqGainsDb, 0, n, gRaw.gainsDb);
        if (eqQs) {
            jsize nq = std::min<jsize>(env->GetArrayLength(eqQs), n);
            env->GetFloatArrayRegion(eqQs, 0, nq, gRaw.qs);
        }
    }
    gHasRaw = true;
    publishLocked();
}

JNIEXPORT void JNICALL
Java_com_autolyrics_web_DspNative_nativeProcess(
        JNIEnv *env, jobject, jobject buffer, jint bytes, jboolean isFloat) {
    if (!gEnabledMirror.load(std::memory_order_relaxed)) return;  // bypass
    if (!tryAcquireProcessing()) return;  // bloque en bypass, sin corte
    struct Guard { ~Guard() { gProcessing.store(false); } } guard;
    void *addr = env->GetDirectBufferAddress(buffer);
    if (!addr || bytes <= 0) return;
    int ch = gChannels.load(std::memory_order_relaxed);
    if (isFloat) {
        int frames = bytes / (4 * ch);
        processFrames((float *)addr, frames);  // in-place, cero copias
    } else {
        // PCM16: convertir a float, procesar y volver, en bloques sobre
        // el scratch estático preasignado (sin malloc por llamada).
        int16_t *pcm = (int16_t *)addr;
        int frames = bytes / (2 * ch);
        for (int done = 0; done < frames; done += PCM_BLOCK) {
            int count = std::min(PCM_BLOCK, frames - done);
            for (int i = 0; i < count * ch; i++)
                gScratch[i] = pcm[done * ch + i] / 32768.0f;
            processFrames(gScratch, count);
            for (int i = 0; i < count * ch; i++) {
                float v = std::clamp(gScratch[i], -1.0f, 1.0f);
                pcm[done * ch + i] = (int16_t)std::lround(v * 32767.0f);
            }
        }
    }
}

JNIEXPORT void JNICALL
Java_com_autolyrics_web_DspNative_nativeReset(JNIEnv *, jobject) {
    gResetRequested.store(true);  // lo consume el hilo de audio
}

}  // extern "C"
