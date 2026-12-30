package com.autolyrics.web

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * Fase 5 Hi-Fi: perfiles de audio independientes por salida.
 * Cada salida (altavoz, cable, Bluetooth, DAC USB, genérica) guarda su
 * propio EQ/DSP; al cambiar la ruta se guarda el perfil saliente y se
 * carga el entrante automáticamente. También hay perfiles con nombre.
 */

enum class OutputKind(val label: String) {
    SPEAKER("Altavoz"),
    WIRED("Audífonos con cable"),
    BLUETOOTH("Bluetooth"),
    USB("DAC USB"),
    GENERIC("Otra salida"),
}

/** Todos los ajustes de audio que guarda un perfil. */
data class AudioProfile(
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Plano",
    val eqBandsMb: List<Int> = emptyList(),
    val bassBoost: Int = 0,
    val virtualizer: Int = 0,
    val loudnessMb: Int = 0,
    val eqParametric: Boolean = false,
    val parametricBands: String = "60,0,10;230,0,10;910,0,10;3600,0,10;14000,0,10",
    val dspEnabled: Boolean = false,
    val dspPreampMb: Int = 0,
    val dspBassMb: Int = 0,
    val dspTrebleMb: Int = 0,
    val dspBalance: Int = 0,
    val dspWidth: Int = 100,
    val dspCrossfeed: Int = 0,
    val dspCompressor: Int = 0,
    val dspLimiter: Boolean = true,
    val dspNormalize: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("eqEnabled", eqEnabled); put("eqPreset", eqPreset)
        put("eqBandsMb", eqBandsMb.joinToString(","))
        put("bassBoost", bassBoost); put("virtualizer", virtualizer)
        put("loudnessMb", loudnessMb); put("eqParametric", eqParametric)
        put("parametricBands", parametricBands); put("dspEnabled", dspEnabled)
        put("dspPreampMb", dspPreampMb); put("dspBassMb", dspBassMb)
        put("dspTrebleMb", dspTrebleMb); put("dspBalance", dspBalance)
        put("dspWidth", dspWidth); put("dspCrossfeed", dspCrossfeed)
        put("dspCompressor", dspCompressor); put("dspLimiter", dspLimiter)
        put("dspNormalize", dspNormalize)
    }

    companion object {
        fun fromJson(json: String?): AudioProfile? = try {
            if (json.isNullOrBlank()) null else JSONObject(json).let { o ->
                AudioProfile(
                    eqEnabled = o.optBoolean("eqEnabled"),
                    eqPreset = o.optString("eqPreset", "Plano"),
                    eqBandsMb = o.optString("eqBandsMb", "")
                        .split(",").mapNotNull { it.toIntOrNull() },
                    bassBoost = o.optInt("bassBoost").coerceIn(0, 1000),
                    virtualizer = o.optInt("virtualizer").coerceIn(0, 1000),
                    loudnessMb = o.optInt("loudnessMb").coerceIn(-1000, 1500),
                    eqParametric = o.optBoolean("eqParametric"),
                    parametricBands = o.optString(
                        "parametricBands", "60,0,10;230,0,10;910,0,10;3600,0,10;14000,0,10",
                    ),
                    dspEnabled = o.optBoolean("dspEnabled"),
                    dspPreampMb = o.optInt("dspPreampMb").coerceIn(-1500, 1500),
                    dspBassMb = o.optInt("dspBassMb").coerceIn(-1200, 1200),
                    dspTrebleMb = o.optInt("dspTrebleMb").coerceIn(-1200, 1200),
                    dspBalance = o.optInt("dspBalance").coerceIn(-100, 100),
                    dspWidth = o.optInt("dspWidth", 100).coerceIn(0, 200),
                    dspCrossfeed = o.optInt("dspCrossfeed").coerceIn(0, 100),
                    dspCompressor = o.optInt("dspCompressor").coerceIn(0, 100),
                    dspLimiter = o.optBoolean("dspLimiter", true),
                    dspNormalize = o.optBoolean("dspNormalize"),
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}

fun Prefs.toAudioProfile() = AudioProfile(
    eqEnabled, eqPreset, eqBandsMb, bassBoost, virtualizer, loudnessMb,
    eqParametric, parametricBands, dspEnabled, dspPreampMb, dspBassMb,
    dspTrebleMb, dspBalance, dspWidth, dspCrossfeed, dspCompressor,
    dspLimiter, dspNormalize,
)

fun Prefs.withAudioProfile(p: AudioProfile) = copy(
    eqEnabled = p.eqEnabled, eqPreset = p.eqPreset, eqBandsMb = p.eqBandsMb,
    bassBoost = p.bassBoost, virtualizer = p.virtualizer,
    loudnessMb = p.loudnessMb, eqParametric = p.eqParametric,
    parametricBands = p.parametricBands, dspEnabled = p.dspEnabled,
    dspPreampMb = p.dspPreampMb, dspBassMb = p.dspBassMb,
    dspTrebleMb = p.dspTrebleMb, dspBalance = p.dspBalance,
    dspWidth = p.dspWidth, dspCrossfeed = p.dspCrossfeed,
    dspCompressor = p.dspCompressor, dspLimiter = p.dspLimiter,
    dspNormalize = p.dspNormalize,
)

class AudioProfileStore(context: Context) {
    private val sp = context.getSharedPreferences("audio_profiles", Context.MODE_PRIVATE)

    var autoSwitch: Boolean
        get() = sp.getBoolean("autoSwitch", true)
        set(v) = sp.edit().putBoolean("autoSwitch", v).apply()

    var activeOutput: OutputKind
        get() = runCatching {
            OutputKind.valueOf(sp.getString("activeOutput", OutputKind.SPEAKER.name)!!)
        }.getOrDefault(OutputKind.SPEAKER)
        set(v) = sp.edit().putString("activeOutput", v.name).apply()

    fun profileFor(output: OutputKind): AudioProfile? =
        AudioProfile.fromJson(sp.getString("out_${output.name}", null))

    fun saveFor(output: OutputKind, profile: AudioProfile) {
        sp.edit().putString("out_${output.name}", profile.toJson().toString()).apply()
    }

    fun customNames(): List<String> =
        (sp.getStringSet("customNames", emptySet()) ?: emptySet()).sorted()

    fun customProfile(name: String): AudioProfile? =
        AudioProfile.fromJson(sp.getString("custom_$name", null))

    fun saveCustom(name: String, profile: AudioProfile) {
        val names = customNames().toMutableSet().apply { add(name) }
        sp.edit()
            .putString("custom_$name", profile.toJson().toString())
            .putStringSet("customNames", names)
            .apply()
    }

    fun deleteCustom(name: String) {
        val names = customNames().toMutableSet().apply { remove(name) }
        sp.edit().remove("custom_$name").putStringSet("customNames", names).apply()
    }
}

/** Ruta de salida probable según los dispositivos conectados. */
object OutputDetector {
    fun current(context: Context): OutputKind {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return OutputKind.GENERIC
        val devices = try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        } catch (_: Exception) {
            emptyList()
        }
        val types = devices.map { it.type }.toSet()
        return when {
            types.any {
                it == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    it == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it == AudioDeviceInfo.TYPE_USB_ACCESSORY
            } -> OutputKind.USB
            types.any {
                it == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it == AudioDeviceInfo.TYPE_BLE_SPEAKER
            } -> OutputKind.BLUETOOTH
            types.any {
                it == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it == AudioDeviceInfo.TYPE_WIRED_HEADSET
            } -> OutputKind.WIRED
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER in types -> OutputKind.SPEAKER
            else -> OutputKind.GENERIC
        }
    }

    /**
     * Cambia de perfil si la ruta cambió: guarda el actual en su salida
     * y carga el de la nueva (o conserva el actual como base si esa
     * salida aún no tiene perfil). Devuelve las prefs resultantes.
     */
    fun syncProfile(context: Context): Prefs {
        val store = AudioProfileStore(context)
        val prefsStore = PrefsStore(context)
        val prefs = prefsStore.load()
        val now = current(context)
        if (!store.autoSwitch || now == store.activeOutput) {
            store.activeOutput = now
            return prefs
        }
        store.saveFor(store.activeOutput, prefs.toAudioProfile())
        val incoming = store.profileFor(now)
        val next = if (incoming != null) prefs.withAudioProfile(incoming) else prefs
        if (incoming == null) store.saveFor(now, next.toAudioProfile())
        store.activeOutput = now
        prefsStore.save(next)
        AudioFx.apply(next)
        return next
    }

    /** Escucha cambios de ruta; devuelve el callback para desregistrar. */
    fun register(context: Context, onChange: (Prefs) -> Unit): AudioDeviceCallback {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) =
                onChange(syncProfile(context))

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) =
                onChange(syncProfile(context))
        }
        am.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        return callback
    }

    fun unregister(context: Context, callback: AudioDeviceCallback) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        try {
            am?.unregisterAudioDeviceCallback(callback)
        } catch (_: Exception) {
        }
    }
}
