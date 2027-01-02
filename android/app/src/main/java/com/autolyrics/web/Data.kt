package com.autolyrics.web

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val uri: Uri,
    val folder: String,
    val path: String,
)

fun loadSongs(context: Context): List<Song> {
    val songs = mutableListOf<Song>()
    val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    } else {
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    }
    val projection = mutableListOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.IS_MUSIC,
    ).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(MediaStore.Audio.Media.RELATIVE_PATH)
        }
    }.toTypedArray()
    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 5000"
    context.contentResolver.query(
        collection, projection, selection, null,
        "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
    )?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
        val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val relPathCol = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
        val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
        while (cursor.moveToNext()) {
            val id = cursor.getLong(idCol)
            val data = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
            val relPath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty() else ""
            val folder = when {
                relPath.isNotBlank() -> relPath.trim('/')
                data.contains('/') -> data.substringBeforeLast('/').substringAfterLast('/')
                else -> "Almacenamiento interno"
            }
            songs += Song(
                id = id,
                title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Sin título",
                artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    ?: "Artista desconocido",
                album = cursor.getString(albumCol)?.takeIf { it.isNotBlank() } ?: "Álbum desconocido",
                albumId = cursor.getLong(albumIdCol),
                durationMs = cursor.getLong(durationCol),
                uri = ContentUris.withAppendedId(collection, id),
                folder = folder,
                path = data,
            )
        }
    }
    return songs
}

fun loadArtwork(context: Context, song: Song, sizePx: Int = 512): Bitmap? {
    // 1) Miniatura de MediaStore (Android 10+)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        try {
            return context.contentResolver.loadThumbnail(song.uri, Size(sizePx, sizePx), null)
        } catch (_: Exception) {
        }
    }
    // 2) Portada del álbum
    try {
        val albumUri = ContentUris.withAppendedId(
            Uri.parse("content://media/external/audio/albumart"), song.albumId,
        )
        context.contentResolver.openInputStream(albumUri)?.use { input ->
            BitmapFactory.decodeStream(input)?.let { return it }
        }
    } catch (_: Exception) {
    }
    // 3) Imagen incrustada en el archivo
    try {
        val retriever = android.media.MediaMetadataRetriever()
        retriever.setDataSource(context, song.uri)
        val bytes = retriever.embeddedPicture
        retriever.release()
        if (bytes != null) return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Exception) {
    }
    return null
}

// ── Letras (LRCLIB) ──────────────────────────────────────────────────────────

data class LyricWord(val timeMs: Long, val text: String)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    // Marcas por palabra (LRC mejorado <mm:ss.xx>palabra); vacío si la
    // fuente solo trae marcas por línea: no se finge sincronía por palabra.
    val words: List<LyricWord> = emptyList(),
)

enum class LyricsSource(val label: String) {
    LOCAL("Archivo .lrc local"),
    MANUAL("Guardada por ti"),
    EMBEDDED("Incrustadas en la canción"),
    LRCLIB("LRCLIB"),
}

sealed interface LyricsResult {
    data class Synced(
        val lines: List<LyricLine>,
        val source: LyricsSource = LyricsSource.LRCLIB,
    ) : LyricsResult
    data class Plain(
        val text: String,
        val source: LyricsSource = LyricsSource.LRCLIB,
    ) : LyricsResult
    data object NotFound : LyricsResult
    data object Instrumental : LyricsResult
}

private fun httpGetJson(url: String): String? {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    conn.setRequestProperty("User-Agent", "AutoLyrics/2.0 (Android)")
    return try {
        if (conn.responseCode in 200..299) {
            conn.inputStream.bufferedReader().use { it.readText() }
        } else null
    } catch (_: Exception) {
        null
    } finally {
        conn.disconnect()
    }
}

fun parseLrc(lrc: String): List<LyricLine> {
    val regex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    val wordRegex = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
    // Etiqueta [offset:±ms] del propio LRC: desplaza todas las marcas.
    val offsetMs = Regex("""(?i)\[offset:\s*([+-]?\d+)\s*]""")
        .find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    fun stamp(m: MatchResult): Long {
        val min = m.groupValues[1].toLong()
        val sec = m.groupValues[2].toLong()
        val frac = m.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return ((min * 60 + sec) * 1000 + frac + offsetMs).coerceAtLeast(0)
    }
    val lines = mutableListOf<LyricLine>()
    for (raw in lrc.lineSequence()) {
        val matches = regex.findAll(raw).toList()
        if (matches.isEmpty()) continue
        val body = raw.replace(regex, "")
        // Palabras con marca <mm:ss.xx>texto (LRC mejorado / karaoke).
        val wordMatches = wordRegex.findAll(body).toList()
        val words = wordMatches.mapIndexed { i, m ->
            val end = wordMatches.getOrNull(i + 1)?.range?.first ?: body.length
            LyricWord(stamp(m), body.substring(m.range.last + 1, end))
        }.filter { it.text.isNotEmpty() }
        val text = body.replace(wordRegex, "").trim()
        for (m in matches) {
            // Con varias marcas de línea (estribillo repetido) las de
            // palabra solo valen para la primera: no se reutilizan mal.
            lines += LyricLine(stamp(m), text, if (matches.size == 1) words else emptyList())
        }
    }
    return lines.sortedBy { it.timeMs }
}

private fun lyricsFromJson(obj: JSONObject): LyricsResult? {
    if (obj.optBoolean("instrumental", false)) return LyricsResult.Instrumental
    val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() }
    if (synced != null) {
        val lines = parseLrc(synced)
        if (lines.isNotEmpty()) return LyricsResult.Synced(lines)
    }
    val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() }
    if (plain != null) return LyricsResult.Plain(plain)
    return null
}

// ── Fase 7 (Objetivo 8): búsqueda manual y letra guardada ──────────────────

data class LrclibCandidate(
    val id: Long, val title: String, val artist: String, val album: String,
    val durationSec: Int, val instrumental: Boolean,
    val syncedLyrics: String?, val plainLyrics: String?,
) {
    fun toResult(): LyricsResult = when {
        instrumental -> LyricsResult.Instrumental
        !syncedLyrics.isNullOrBlank() && parseLrc(syncedLyrics).isNotEmpty() ->
            LyricsResult.Synced(parseLrc(syncedLyrics), LyricsSource.MANUAL)
        !plainLyrics.isNullOrBlank() -> LyricsResult.Plain(plainLyrics.trim(), LyricsSource.MANUAL)
        else -> LyricsResult.NotFound
    }
    fun rawText(): String = syncedLyrics?.takeIf { it.isNotBlank() } ?: plainLyrics.orEmpty()
}

suspend fun searchLrclib(title: String, artist: String): List<LrclibCandidate> =
    withContext(Dispatchers.IO) {
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        val url = "https://lrclib.net/api/search?track_name=${enc(title)}" +
            if (artist.isNotBlank()) "&artist_name=${enc(artist)}" else ""
        val body = httpGetJson(url) ?: return@withContext emptyList()
        try {
            val arr = JSONArray(body)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                LrclibCandidate(
                    id = o.optLong("id"), title = o.optString("trackName"),
                    artist = o.optString("artistName"), album = o.optString("albumName"),
                    durationSec = o.optInt("duration"),
                    instrumental = o.optBoolean("instrumental", false),
                    syncedLyrics = o.optString("syncedLyrics").takeIf { it.isNotBlank() },
                    plainLyrics = o.optString("plainLyrics").takeIf { it.isNotBlank() },
                )
            }
        } catch (_: Exception) { emptyList() }
    }

fun savedLyricsFile(context: Context, song: Song): File =
    File(File(context.filesDir, "lyrics").apply { mkdirs() }, "${song.id}.lrc")

/** Guarda la letra elegida: en la app y, si se puede, como .lrc junto a la canción. */
fun saveManualLyrics(context: Context, song: Song, text: String): Boolean {
    var ok = false
    try { savedLyricsFile(context, song).writeText(text); ok = true } catch (_: Exception) {}
    if (song.path.isNotBlank()) {
        try { File(song.path.substringBeforeLast('.') + ".lrc").writeText(text) } catch (_: Exception) {}
    }
    return ok
}

fun deleteManualLyrics(context: Context, song: Song): Boolean {
    var ok = true
    try { savedLyricsFile(context, song).delete() } catch (_: Exception) { ok = false }
    // V4: también el .lrc junto a la canción, o la letra reaparecía.
    if (song.path.isNotBlank()) {
        try {
            val sidecar = File(song.path.substringBeforeLast('.') + ".lrc")
            if (sidecar.exists() && !sidecar.delete()) ok = false
        } catch (_: Exception) { ok = false }
    }
    try { File(File(context.cacheDir, "lyrics-cache"), "${song.id}.json").delete() }
    catch (_: Exception) {}
    return ok
}

/**
 * Orden de búsqueda de letras (Fase 6):
 * 1) archivo .lrc junto a la canción, 2) letras incrustadas en el
 * archivo (SYLT/LRC con marcas, o texto plano USLT/Vorbis/©lyr),
 * 3) LRCLIB. Así no se depende solo de LRCLIB.
 */
suspend fun fetchLyrics(context: Context, song: Song): LyricsResult =
    withContext(Dispatchers.IO) {
    // 0) Letra guardada por el usuario (búsqueda manual, Fase 7): manda.
    try {
        val saved = savedLyricsFile(context, song)
        if (saved.canRead()) {
            val text = saved.readText()
            val lines = parseLrc(text)
            if (lines.isNotEmpty()) return@withContext LyricsResult.Synced(lines, LyricsSource.MANUAL)
            if (text.isNotBlank()) return@withContext LyricsResult.Plain(text.trim(), LyricsSource.MANUAL)
        }
    } catch (_: Exception) {}
    // 1) Archivo .lrc junto a la canción, si existe
    if (song.path.isNotBlank()) {
        val lrcFile = File(song.path.substringBeforeLast('.') + ".lrc")
        try {
            if (lrcFile.canRead()) {
                val text = lrcFile.readText()
                val lines = parseLrc(text)
                if (lines.isNotEmpty()) {
                    return@withContext LyricsResult.Synced(lines, LyricsSource.LOCAL)
                }
                if (text.isNotBlank()) {
                    return@withContext LyricsResult.Plain(text.trim(), LyricsSource.LOCAL)
                }
            }
        } catch (_: Exception) {
        }
    }
    // 2) Letras incrustadas en el propio archivo
    val embedded = readEmbeddedTags(context, song)
    if (embedded.syncedLyrics.isNotEmpty()) {
        return@withContext LyricsResult.Synced(
            embedded.syncedLyrics, LyricsSource.EMBEDDED,
        )
    }
    embedded.plainLyrics?.takeIf { it.isNotBlank() }?.let { text ->
        val lines = parseLrc(text)
        return@withContext if (lines.isNotEmpty()) {
            LyricsResult.Synced(lines, LyricsSource.EMBEDDED)
        } else {
            LyricsResult.Plain(text.trim(), LyricsSource.EMBEDDED)
        }
    }
    // 3) LRCLIB (V4: caché en disco por canción, también el no-encontrado)
    val cacheFile = File(File(context.cacheDir, "lyrics-cache").apply { mkdirs() }, "${song.id}.json")
    try {
        if (cacheFile.canRead() &&
            System.currentTimeMillis() - cacheFile.lastModified() < 30L * 24 * 3600 * 1000
        ) {
            val cached = cacheFile.readText()
            if (cached == "NOT_FOUND") return@withContext LyricsResult.NotFound
            lyricsFromJson(JSONObject(cached))?.let { return@withContext it }
        }
    } catch (_: Exception) {}
    fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    val durationSec = (song.durationMs / 1000).toInt()
    val getUrl = "https://lrclib.net/api/get?artist_name=${enc(song.artist)}" +
        "&track_name=${enc(song.title)}&album_name=${enc(song.album)}&duration=$durationSec"
    httpGetJson(getUrl)?.let { body ->
        try {
            lyricsFromJson(JSONObject(body))?.let {
                runCatching { cacheFile.writeText(body) }
                return@withContext it
            }
        } catch (_: Exception) {
        }
    }
    val searchUrl = "https://lrclib.net/api/search?track_name=${enc(song.title)}" +
        "&artist_name=${enc(song.artist)}"
    httpGetJson(searchUrl)?.let { body ->
        try {
            val arr = JSONArray(body)
            var best: JSONObject? = null
            var bestDiff = Int.MAX_VALUE
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val diff = kotlin.math.abs(item.optInt("duration", 0) - durationSec)
                if (diff < bestDiff) {
                    bestDiff = diff
                    best = item
                }
            }
            best?.let { b -> lyricsFromJson(b)?.let {
                runCatching { cacheFile.writeText(b.toString()) }
                return@withContext it
            } }
        } catch (_: Exception) {
        }
    }
    runCatching { cacheFile.writeText("NOT_FOUND") }
    LyricsResult.NotFound
}

// ── Preferencias ─────────────────────────────────────────────────────────────

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

data class Prefs(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val seedIndex: Int = 0,
    val lyricsFontScale: Float = 1.0f,
    val roundCover: Boolean = false,
    val shortFolders: Boolean = true,
    // Carpetas: por defecto se usa todo excepto las apartadas; en modo
    // "solo elegidas" solo se usan las marcadas.
    val onlySelectedFolders: Boolean = false,
    val excludedFolders: Set<String> = emptySet(),
    val includedFolders: Set<String> = emptySet(),
    // Mejoras de audio (efectos del sistema sobre la sesión de ExoPlayer)
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Plano",
    val eqBandsMb: List<Int> = emptyList(),
    val bassBoost: Int = 0,
    val virtualizer: Int = 0,
    val loudnessMb: Int = 0,
    // Ecualizador: gráfico (bandas del dispositivo) o paramétrico
    // (curva frecuencia/ganancia/Q traducida a esas bandas).
    val eqParametric: Boolean = false,
    // Puntos paramétricos "freqHz,gainMb,q*10" separados por ";"
    val parametricBands: String = "60,0,10;230,0,10;910,0,10;3600,0,10;14000,0,10",
    // Estilos: botones, tipografía y esquinas
    val buttonShape: Int = 0, // 0 píldora, 1 redondos, 2 cuadrados
    val fontStyle: Int = 0, // 0 sistema, 1 serif, 2 monoespaciada, 3 cursiva
    val cornerStyle: Int = 1, // 0 rectas, 1 suaves, 2 muy redondas
    // Fase 2: personalización extrema
    val customColorEnabled: Boolean = false,
    val customColorArgb: Int = 0xFF6750A4.toInt(),
    val backgroundStyle: Int = 0, // 0 degradado, 1 sólido, 2 AMOLED, 3 portada difuminada, 4 imagen propia
    val customBackgroundPath: String = "",
    val surfaceAlpha: Float = 1.0f,
    val controlSize: Int = 1, // 0 compacto, 1 normal, 2 grande
    val playerLayout: Int = 0, // 0 portada grande, 1 minimalista, 2 centrado
    val animationMode: Int = 0, // 0 activadas, 1 reducidas, 2 desactivadas
    val swipeGestures: Boolean = true,
    val doubleTapGesture: Boolean = true,
    val libraryGrid: Boolean = false,
    val libraryCoverSize: Int = 1, // 0 pequeña, 1 normal, 2 grande
    // Fase 3: motor DSP propio en C++ (sustituye audiofx si está activo)
    val dspEnabled: Boolean = false,
    val dspPreampMb: Int = 0,
    val dspBassMb: Int = 0,
    val dspTrebleMb: Int = 0,
    val dspBalance: Int = 0, // -100..100
    val dspWidth: Int = 100, // 0..200, 100 = normal
    val dspCrossfeed: Int = 0, // 0..100
    val dspCompressor: Int = 0, // 0..100
    val dspLimiter: Boolean = true,
    val dspNormalize: Boolean = false,
    val dspFirEnabled: Boolean = false, // Fase 8: FIR fase lineal opcional
    val dspFirCutoffKhz: Int = 16, // 8..20 kHz
    // Fase 6: funciones avanzadas
    val crossfadeSec: Int = 0, // 0 = sin fundido entre canciones, máx 12
    val replayGainMode: Int = 0, // 0 apagado, 1 por canción, 2 por álbum
    val fadeMs: Int = 300, // fundido al reproducir/pausar, 0 = directo
    val playbackSpeed: Float = 1.0f,
    val lyricsOffsetMs: Int = 0, // ajuste fino global; el de cada canción manda
    // ── Etapa 2: letras (Modo 1 inmersivo por defecto) ──────────────────
    // 0 karaoke clásico, 1 inmersivo, 2 lectura, 3 minimalista, 4 cine,
    // 5 pantalla completa, 6 por palabra (solo si hay marcas por palabra)
    val lyricsMode: Int = 1,
    val lyricsCurrentSp: Float = 40f, // línea actual, enorme
    val lyricsPrevSp: Float = 24f,
    val lyricsNextSp: Float = 26f,
    val lyricsWeight: Int = 700, // 400..900
    val lyricsLineSpacing: Float = 1.15f, // multiplicador del interlineado
    val lyricsAlign: Int = 0, // 0 izquierda, 1 centro, 2 derecha
    val lyricsMarginDp: Int = 24,
    val lyricsColorCurrent: Int = 0xFFFFFFFF.toInt(),
    val lyricsColorPrev: Int = 0x8CFFFFFF.toInt(),
    val lyricsColorNext: Int = 0xB3FFFFFF.toInt(),
    val lyricsColorHighlight: Int = 0xFFD0BCFF.toInt(), // palabra cantada
    val lyricsShadow: Boolean = true,
    val lyricsOutline: Boolean = false,
    val lyricsPinchZoom: Boolean = true, // pellizcar = tamaño
    val lyricsSwipeSong: Boolean = true, // deslizar = cambiar canción
    val lyricsDoubleTapPause: Boolean = true,
    val lyricsTapControls: Boolean = true, // tocar = mostrar/ocultar controles
    val lyricsAutoHideControls: Boolean = true, // pantalla casi completa
    val visualizerEnabled: Boolean = true,
    val resumeEnabled: Boolean = true,
    // ── Etapa 3: centro de personalización (Panel A, Identidad C) ──────
    val identity: Int = 2, // 0 Editorial, 1 Hi-Fi/Estudio, 2 Glass/Neón (C)
    val useCustomTheme: Boolean = false,
    val themePrimary: Int = 0xFFB388FF.toInt(),
    val themeSecondary: Int = 0xFF7C4DFF.toInt(),
    val themeAccent: Int = 0xFF00E5FF.toInt(),
    val themeBackground: Int = 0xFF120826.toInt(),
    val themeSurface: Int = 0xFF1E1238.toInt(),
    val themeCard: Int = 0xFF28194A.toInt(),
    val themeButton: Int = 0xFF7C4DFF.toInt(),
    val themeText: Int = 0xFFF5F0FF.toInt(),
    val themeIcon: Int = 0xFFD0BCFF.toInt(),
    val themeBar: Int = 0xFF00E5FF.toInt(),
    val themeBorder: Int = 0xFF4A3670.toInt(),
    val gradientStart: Int = 0xFF311B92.toInt(),
    val gradientEnd: Int = 0xFF120826.toInt(),
    val bgLibraryStyle: Int = 0, // 0 degradado identidad, 1 sólido, 2 degradado propio, 3 AMOLED
    val bgLyricsStyle: Int = 0, // 0 identidad, 1 sólido, 2 degradado propio, 3 AMOLED
    val bgDarken: Float = 0.55f,
    val bgBlurDp: Int = 48,
    val coverShape: Int = 0, // 0 redondeada, 1 círculo, 2 cuadrada, 3 muy redonda
    val coverScale: Float = 1.0f,
    val controlSpacing: Int = 8,
    val showShuffleRepeat: Boolean = true,
    val progressStyle: Int = 0, // 0 normal, 1 acento, 2 fina
    val fontScaleGlobal: Float = 1.0f,
    val fontWeightGlobal: Int = 400,
    val letterSpacingEm: Float = 0.0f,
    val importedFontPath: String = "",
    val animationSpeed: Float = 1.0f,
    val animationIntensity: Float = 1.0f,
    val libraryColumns: Int = 0, // 0 adaptativo, 2, 3, 4
    val libraryDensity: Int = 1, // 0 compacta, 1 normal, 2 amplia
    val librarySort: Int = 0, // 0 título, 1 artista, 2 álbum, 3 duración
    val libraryCardStyle: Int = 0, // 0 cristal, 1 plana, 2 borde neón
    val showTabFolders: Boolean = true,
    val showTabAlbums: Boolean = true,
    val showTabArtists: Boolean = true,
    // ── Etapas 4+6: diseño del reproductor y visualizador ─────────────
    val playerDesignId: Int = 0, // PlayerDesign.id; 0 Glass/Neón (Identidad C)
    val visualizerStyle: Int = 1, // VisualizerStyle ordinal; 1 Barras
    val visualizerSensitivity: Float = 1.0f,
    val visualizerBarCount: Int = 24,
    val visualizerHeightDp: Int = 72,
    val visualizerSizeScale: Float = 1.0f,
    val visualizerAlpha: Float = 1.0f,
    val visualizerIntensity: Float = 1.0f,
    val visualizerFallSpeed: Float = 0.45f,
    val visualizerSmoothing: Float = 0.35f,
    val visualizerUseThemeColor: Boolean = true,
    val visualizerColorArgb: Int = 0xFF00E5FF.toInt(),
    val visualizerShowPeakCaps: Boolean = true,
    // V4 Studio: herencia Global -> Pantalla -> Componente. JSON
    // {"pantalla":{"rol":argb}} / {"componente":{"rol":argb}}.
    val screenOverridesJson: String = "{}",
    val componentOverridesJson: String = "{}",
    // V4 Bloque 2: composición ordenada de bloques del reproductor
    // (JSON array de ids, ver PlayerBlocks.kt). Campo 123 de Prefs.
    val playerBlocksJson: String = DEFAULT_PLAYER_BLOCKS_JSON,
)

fun Prefs.isFolderUsed(folder: String): Boolean =
    if (onlySelectedFolders) folder in includedFolders else folder !in excludedFolders

class PrefsStore(context: Context) {
    private val sp = context.getSharedPreferences("autolyrics_prefs", Context.MODE_PRIVATE)

    fun load(): Prefs = Prefs(
        themeMode = runCatching {
            ThemeMode.valueOf(sp.getString("themeMode", ThemeMode.SYSTEM.name)!!)
        }.getOrDefault(ThemeMode.SYSTEM),
        dynamicColor = sp.getBoolean("dynamicColor", true),
        seedIndex = sp.getInt("seedIndex", 0),
        lyricsFontScale = sp.getFloat("lyricsFontScale", 1.0f),
        roundCover = sp.getBoolean("roundCover", false),
        shortFolders = sp.getBoolean("shortFolders", true),
        onlySelectedFolders = sp.getBoolean("onlySelectedFolders", false),
        excludedFolders = sp.getStringSet("excludedFolders", emptySet()) ?: emptySet(),
        includedFolders = sp.getStringSet("includedFolders", emptySet()) ?: emptySet(),
        eqEnabled = sp.getBoolean("eqEnabled", false),
        eqPreset = sp.getString("eqPreset", "Plano") ?: "Plano",
        eqBandsMb = sp.getString("eqBandsMb", "")
            ?.split(",")?.mapNotNull { it.toIntOrNull() } ?: emptyList(),
        bassBoost = sp.getInt("bassBoost", 0),
        virtualizer = sp.getInt("virtualizer", 0),
        loudnessMb = sp.getInt("loudnessMb", 0),
        eqParametric = sp.getBoolean("eqParametric", false),
        parametricBands = sp.getString("parametricBands", null)
            ?: "60,0,10;230,0,10;910,0,10;3600,0,10;14000,0,10",
        buttonShape = sp.getInt("buttonShape", 0),
        fontStyle = sp.getInt("fontStyle", 0),
        cornerStyle = sp.getInt("cornerStyle", 1),
        customColorEnabled = sp.getBoolean("customColorEnabled", false),
        customColorArgb = sp.getInt("customColorArgb", 0xFF6750A4.toInt()),
        backgroundStyle = sp.getInt("backgroundStyle", 0).coerceIn(0, 4),
        customBackgroundPath = sp.getString("customBackgroundPath", "") ?: "",
        surfaceAlpha = sp.getFloat("surfaceAlpha", 1.0f),
        controlSize = sp.getInt("controlSize", 1),
        playerLayout = sp.getInt("playerLayout", 0),
        animationMode = sp.getInt("animationMode", 0),
        swipeGestures = sp.getBoolean("swipeGestures", true),
        doubleTapGesture = sp.getBoolean("doubleTapGesture", true),
        libraryGrid = sp.getBoolean("libraryGrid", false),
        libraryCoverSize = sp.getInt("libraryCoverSize", 1),
        dspEnabled = sp.getBoolean("dspEnabled", false),
        dspPreampMb = sp.getInt("dspPreampMb", 0),
        dspBassMb = sp.getInt("dspBassMb", 0),
        dspTrebleMb = sp.getInt("dspTrebleMb", 0),
        dspBalance = sp.getInt("dspBalance", 0),
        dspWidth = sp.getInt("dspWidth", 100),
        dspCrossfeed = sp.getInt("dspCrossfeed", 0),
        dspCompressor = sp.getInt("dspCompressor", 0),
        dspLimiter = sp.getBoolean("dspLimiter", true),
        dspNormalize = sp.getBoolean("dspNormalize", false),
        dspFirEnabled = sp.getBoolean("dspFirEnabled", false),
        dspFirCutoffKhz = sp.getInt("dspFirCutoffKhz", 16).coerceIn(8, 20),
        crossfadeSec = sp.getInt("crossfadeSec", 0).coerceIn(0, 12),
        replayGainMode = sp.getInt("replayGainMode", 0).coerceIn(0, 2),
        fadeMs = sp.getInt("fadeMs", 300).coerceIn(0, 2000),
        playbackSpeed = sp.getFloat("playbackSpeed", 1.0f).coerceIn(0.5f, 2.0f),
        lyricsOffsetMs = sp.getInt("lyricsOffsetMs", 0).coerceIn(-5000, 5000),
        lyricsMode = sp.getInt("lyricsMode", 1).coerceIn(0, 6),
        lyricsCurrentSp = sp.getFloat("lyricsCurrentSp", 40f).coerceIn(16f, 72f),
        lyricsPrevSp = sp.getFloat("lyricsPrevSp", 24f).coerceIn(12f, 48f),
        lyricsNextSp = sp.getFloat("lyricsNextSp", 26f).coerceIn(12f, 48f),
        lyricsWeight = sp.getInt("lyricsWeight", 700).coerceIn(400, 900),
        lyricsLineSpacing = sp.getFloat("lyricsLineSpacing", 1.15f).coerceIn(0.9f, 1.8f),
        lyricsAlign = sp.getInt("lyricsAlign", 0).coerceIn(0, 2),
        lyricsMarginDp = sp.getInt("lyricsMarginDp", 24).coerceIn(0, 64),
        lyricsColorCurrent = sp.getInt("lyricsColorCurrent", 0xFFFFFFFF.toInt()),
        lyricsColorPrev = sp.getInt("lyricsColorPrev", 0x8CFFFFFF.toInt()),
        lyricsColorNext = sp.getInt("lyricsColorNext", 0xB3FFFFFF.toInt()),
        lyricsColorHighlight = sp.getInt("lyricsColorHighlight", 0xFFD0BCFF.toInt()),
        lyricsShadow = sp.getBoolean("lyricsShadow", true),
        lyricsOutline = sp.getBoolean("lyricsOutline", false),
        lyricsPinchZoom = sp.getBoolean("lyricsPinchZoom", true),
        lyricsSwipeSong = sp.getBoolean("lyricsSwipeSong", true),
        lyricsDoubleTapPause = sp.getBoolean("lyricsDoubleTapPause", true),
        lyricsTapControls = sp.getBoolean("lyricsTapControls", true),
        lyricsAutoHideControls = sp.getBoolean("lyricsAutoHideControls", true),
        visualizerEnabled = sp.getBoolean("visualizerEnabled", true),
        resumeEnabled = sp.getBoolean("resumeEnabled", true),
        identity = sp.getInt("identity", 2).coerceIn(0, 2),
        useCustomTheme = sp.getBoolean("useCustomTheme", false),
        themePrimary = sp.getInt("themePrimary", 0xFFB388FF.toInt()),
        themeSecondary = sp.getInt("themeSecondary", 0xFF7C4DFF.toInt()),
        themeAccent = sp.getInt("themeAccent", 0xFF00E5FF.toInt()),
        themeBackground = sp.getInt("themeBackground", 0xFF120826.toInt()),
        themeSurface = sp.getInt("themeSurface", 0xFF1E1238.toInt()),
        themeCard = sp.getInt("themeCard", 0xFF28194A.toInt()),
        themeButton = sp.getInt("themeButton", 0xFF7C4DFF.toInt()),
        themeText = sp.getInt("themeText", 0xFFF5F0FF.toInt()),
        themeIcon = sp.getInt("themeIcon", 0xFFD0BCFF.toInt()),
        themeBar = sp.getInt("themeBar", 0xFF00E5FF.toInt()),
        themeBorder = sp.getInt("themeBorder", 0xFF4A3670.toInt()),
        gradientStart = sp.getInt("gradientStart", 0xFF311B92.toInt()),
        gradientEnd = sp.getInt("gradientEnd", 0xFF120826.toInt()),
        bgLibraryStyle = sp.getInt("bgLibraryStyle", 0).coerceIn(0, 3),
        bgLyricsStyle = sp.getInt("bgLyricsStyle", 0).coerceIn(0, 3),
        bgDarken = sp.getFloat("bgDarken", 0.55f).coerceIn(0f, 0.9f),
        bgBlurDp = sp.getInt("bgBlurDp", 48).coerceIn(0, 80),
        coverShape = sp.getInt("coverShape", 0).coerceIn(0, 3),
        coverScale = sp.getFloat("coverScale", 1.0f).coerceIn(0.6f, 1.0f),
        controlSpacing = sp.getInt("controlSpacing", 8).coerceIn(0, 32),
        showShuffleRepeat = sp.getBoolean("showShuffleRepeat", true),
        progressStyle = sp.getInt("progressStyle", 0).coerceIn(0, 2),
        fontScaleGlobal = sp.getFloat("fontScaleGlobal", 1.0f).coerceIn(0.8f, 1.4f),
        fontWeightGlobal = sp.getInt("fontWeightGlobal", 400).coerceIn(300, 800),
        letterSpacingEm = sp.getFloat("letterSpacingEm", 0.0f).coerceIn(-0.02f, 0.12f),
        importedFontPath = sp.getString("importedFontPath", "") ?: "",
        animationSpeed = sp.getFloat("animationSpeed", 1.0f).coerceIn(0.25f, 2.5f),
        animationIntensity = sp.getFloat("animationIntensity", 1.0f).coerceIn(0f, 1.5f),
        libraryColumns = sp.getInt("libraryColumns", 0).coerceIn(0, 4),
        libraryDensity = sp.getInt("libraryDensity", 1).coerceIn(0, 2),
        librarySort = sp.getInt("librarySort", 0).coerceIn(0, 3),
        libraryCardStyle = sp.getInt("libraryCardStyle", 0).coerceIn(0, 2),
        showTabFolders = sp.getBoolean("showTabFolders", true),
        showTabAlbums = sp.getBoolean("showTabAlbums", true),
        showTabArtists = sp.getBoolean("showTabArtists", true),
        playerDesignId = sp.getInt("playerDesignId", 0).coerceIn(0, 10),
        visualizerStyle = sp.getInt("visualizerStyle", 1).coerceIn(0, 8),
        visualizerSensitivity = sp.getFloat("visualizerSensitivity", 1.0f).coerceIn(0.2f, 3f),
        visualizerBarCount = sp.getInt("visualizerBarCount", 24).coerceIn(4, 64),
        visualizerHeightDp = sp.getInt("visualizerHeightDp", 72).coerceIn(24, 240),
        visualizerSizeScale = sp.getFloat("visualizerSizeScale", 1.0f).coerceIn(0.4f, 2.5f),
        visualizerAlpha = sp.getFloat("visualizerAlpha", 1.0f).coerceIn(0f, 1f),
        visualizerIntensity = sp.getFloat("visualizerIntensity", 1.0f).coerceIn(0f, 2f),
        visualizerFallSpeed = sp.getFloat("visualizerFallSpeed", 0.45f).coerceIn(0f, 1f),
        visualizerSmoothing = sp.getFloat("visualizerSmoothing", 0.35f).coerceIn(0f, 1f),
        visualizerUseThemeColor = sp.getBoolean("visualizerUseThemeColor", true),
        visualizerColorArgb = sp.getInt("visualizerColorArgb", 0xFF00E5FF.toInt()),
        visualizerShowPeakCaps = sp.getBoolean("visualizerShowPeakCaps", true),
        screenOverridesJson = sp.getString("screenOverridesJson", "{}") ?: "{}",
        componentOverridesJson = sp.getString("componentOverridesJson", "{}") ?: "{}",
        playerBlocksJson = sp.getString("playerBlocksJson", DEFAULT_PLAYER_BLOCKS_JSON)
            ?.let { canonicalPlayerBlocksJson(it) } ?: DEFAULT_PLAYER_BLOCKS_JSON,
    )

    fun save(prefs: Prefs) {
        sp.edit()
            .putString("themeMode", prefs.themeMode.name)
            .putBoolean("dynamicColor", prefs.dynamicColor)
            .putInt("seedIndex", prefs.seedIndex)
            .putFloat("lyricsFontScale", prefs.lyricsFontScale)
            .putBoolean("roundCover", prefs.roundCover)
            .putBoolean("shortFolders", prefs.shortFolders)
            .putBoolean("onlySelectedFolders", prefs.onlySelectedFolders)
            .putStringSet("excludedFolders", prefs.excludedFolders)
            .putStringSet("includedFolders", prefs.includedFolders)
            .putBoolean("eqEnabled", prefs.eqEnabled)
            .putString("eqPreset", prefs.eqPreset)
            .putString("eqBandsMb", prefs.eqBandsMb.joinToString(","))
            .putInt("bassBoost", prefs.bassBoost)
            .putInt("virtualizer", prefs.virtualizer)
            .putInt("loudnessMb", prefs.loudnessMb)
            .putBoolean("eqParametric", prefs.eqParametric)
            .putString("parametricBands", prefs.parametricBands)
            .putInt("buttonShape", prefs.buttonShape)
            .putInt("fontStyle", prefs.fontStyle)
            .putInt("cornerStyle", prefs.cornerStyle)
            .putBoolean("customColorEnabled", prefs.customColorEnabled)
            .putInt("customColorArgb", prefs.customColorArgb)
            .putInt("backgroundStyle", prefs.backgroundStyle)
            .putString("customBackgroundPath", prefs.customBackgroundPath)
            .putFloat("surfaceAlpha", prefs.surfaceAlpha)
            .putInt("controlSize", prefs.controlSize)
            .putInt("playerLayout", prefs.playerLayout)
            .putInt("animationMode", prefs.animationMode)
            .putBoolean("swipeGestures", prefs.swipeGestures)
            .putBoolean("doubleTapGesture", prefs.doubleTapGesture)
            .putBoolean("libraryGrid", prefs.libraryGrid)
            .putInt("libraryCoverSize", prefs.libraryCoverSize)
            .putBoolean("dspEnabled", prefs.dspEnabled)
            .putInt("dspPreampMb", prefs.dspPreampMb)
            .putInt("dspBassMb", prefs.dspBassMb)
            .putInt("dspTrebleMb", prefs.dspTrebleMb)
            .putInt("dspBalance", prefs.dspBalance)
            .putInt("dspWidth", prefs.dspWidth)
            .putInt("dspCrossfeed", prefs.dspCrossfeed)
            .putInt("dspCompressor", prefs.dspCompressor)
            .putBoolean("dspLimiter", prefs.dspLimiter)
            .putBoolean("dspNormalize", prefs.dspNormalize)
            .putBoolean("dspFirEnabled", prefs.dspFirEnabled)
            .putInt("dspFirCutoffKhz", prefs.dspFirCutoffKhz)
            .putInt("crossfadeSec", prefs.crossfadeSec)
            .putInt("replayGainMode", prefs.replayGainMode)
            .putInt("fadeMs", prefs.fadeMs)
            .putFloat("playbackSpeed", prefs.playbackSpeed)
            .putInt("lyricsOffsetMs", prefs.lyricsOffsetMs)
            .putInt("lyricsMode", prefs.lyricsMode)
            .putFloat("lyricsCurrentSp", prefs.lyricsCurrentSp)
            .putFloat("lyricsPrevSp", prefs.lyricsPrevSp)
            .putFloat("lyricsNextSp", prefs.lyricsNextSp)
            .putInt("lyricsWeight", prefs.lyricsWeight)
            .putFloat("lyricsLineSpacing", prefs.lyricsLineSpacing)
            .putInt("lyricsAlign", prefs.lyricsAlign)
            .putInt("lyricsMarginDp", prefs.lyricsMarginDp)
            .putInt("lyricsColorCurrent", prefs.lyricsColorCurrent)
            .putInt("lyricsColorPrev", prefs.lyricsColorPrev)
            .putInt("lyricsColorNext", prefs.lyricsColorNext)
            .putInt("lyricsColorHighlight", prefs.lyricsColorHighlight)
            .putBoolean("lyricsShadow", prefs.lyricsShadow)
            .putBoolean("lyricsOutline", prefs.lyricsOutline)
            .putBoolean("lyricsPinchZoom", prefs.lyricsPinchZoom)
            .putBoolean("lyricsSwipeSong", prefs.lyricsSwipeSong)
            .putBoolean("lyricsDoubleTapPause", prefs.lyricsDoubleTapPause)
            .putBoolean("lyricsTapControls", prefs.lyricsTapControls)
            .putBoolean("lyricsAutoHideControls", prefs.lyricsAutoHideControls)
            .putBoolean("visualizerEnabled", prefs.visualizerEnabled)
            .putBoolean("resumeEnabled", prefs.resumeEnabled)
            .putInt("identity", prefs.identity)
            .putBoolean("useCustomTheme", prefs.useCustomTheme)
            .putInt("themePrimary", prefs.themePrimary)
            .putInt("themeSecondary", prefs.themeSecondary)
            .putInt("themeAccent", prefs.themeAccent)
            .putInt("themeBackground", prefs.themeBackground)
            .putInt("themeSurface", prefs.themeSurface)
            .putInt("themeCard", prefs.themeCard)
            .putInt("themeButton", prefs.themeButton)
            .putInt("themeText", prefs.themeText)
            .putInt("themeIcon", prefs.themeIcon)
            .putInt("themeBar", prefs.themeBar)
            .putInt("themeBorder", prefs.themeBorder)
            .putInt("gradientStart", prefs.gradientStart)
            .putInt("gradientEnd", prefs.gradientEnd)
            .putInt("bgLibraryStyle", prefs.bgLibraryStyle)
            .putInt("bgLyricsStyle", prefs.bgLyricsStyle)
            .putFloat("bgDarken", prefs.bgDarken)
            .putInt("bgBlurDp", prefs.bgBlurDp)
            .putInt("coverShape", prefs.coverShape)
            .putFloat("coverScale", prefs.coverScale)
            .putInt("controlSpacing", prefs.controlSpacing)
            .putBoolean("showShuffleRepeat", prefs.showShuffleRepeat)
            .putInt("progressStyle", prefs.progressStyle)
            .putFloat("fontScaleGlobal", prefs.fontScaleGlobal)
            .putInt("fontWeightGlobal", prefs.fontWeightGlobal)
            .putFloat("letterSpacingEm", prefs.letterSpacingEm)
            .putString("importedFontPath", prefs.importedFontPath)
            .putFloat("animationSpeed", prefs.animationSpeed)
            .putFloat("animationIntensity", prefs.animationIntensity)
            .putInt("libraryColumns", prefs.libraryColumns)
            .putInt("libraryDensity", prefs.libraryDensity)
            .putInt("librarySort", prefs.librarySort)
            .putInt("libraryCardStyle", prefs.libraryCardStyle)
            .putBoolean("showTabFolders", prefs.showTabFolders)
            .putBoolean("showTabAlbums", prefs.showTabAlbums)
            .putBoolean("showTabArtists", prefs.showTabArtists)
            .putInt("playerDesignId", prefs.playerDesignId)
            .putInt("visualizerStyle", prefs.visualizerStyle)
            .putFloat("visualizerSensitivity", prefs.visualizerSensitivity)
            .putInt("visualizerBarCount", prefs.visualizerBarCount)
            .putInt("visualizerHeightDp", prefs.visualizerHeightDp)
            .putFloat("visualizerSizeScale", prefs.visualizerSizeScale)
            .putFloat("visualizerAlpha", prefs.visualizerAlpha)
            .putFloat("visualizerIntensity", prefs.visualizerIntensity)
            .putFloat("visualizerFallSpeed", prefs.visualizerFallSpeed)
            .putFloat("visualizerSmoothing", prefs.visualizerSmoothing)
            .putBoolean("visualizerUseThemeColor", prefs.visualizerUseThemeColor)
            .putInt("visualizerColorArgb", prefs.visualizerColorArgb)
            .putBoolean("visualizerShowPeakCaps", prefs.visualizerShowPeakCaps)
            .putString("screenOverridesJson", prefs.screenOverridesJson)
            .putString("componentOverridesJson", prefs.componentOverridesJson)
            .putString("playerBlocksJson", prefs.playerBlocksJson)
            .apply()
    }

    // Etapa 2: offset fino de letras por canción (ms). Sin valor propio
    // se usa el global de Prefs.lyricsOffsetMs.
    fun lyricsOffsetFor(songId: Long): Int? =
        if (sp.contains("lyricsOffset_$songId")) {
            sp.getInt("lyricsOffset_$songId", 0).coerceIn(-10000, 10000)
        } else null

    fun saveLyricsOffset(songId: Long, offsetMs: Int) {
        sp.edit().putInt("lyricsOffset_$songId", offsetMs.coerceIn(-10000, 10000)).apply()
    }

    fun clearLyricsOffset(songId: Long) {
        sp.edit().remove("lyricsOffset_$songId").apply()
    }

    // Reanudación (Fase 6): última cola, canción y posición.
    fun saveResume(queueIds: List<Long>, index: Int, positionMs: Long) {
        sp.edit()
            .putString("resumeQueue", queueIds.joinToString(","))
            .putInt("resumeIndex", index)
            .putLong("resumePositionMs", positionMs)
            .apply()
    }

    fun loadResume(): Triple<List<Long>, Int, Long>? {
        val ids = sp.getString("resumeQueue", "")
            ?.split(",")?.mapNotNull { it.toLongOrNull() }.orEmpty()
        if (ids.isEmpty()) return null
        return Triple(ids, sp.getInt("resumeIndex", 0), sp.getLong("resumePositionMs", 0L))
    }
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%d:%02d".format(min, sec)
}


// Perfil completo exportable/importable (JSON, los 123 campos de Prefs).
// Rutas locales (fondo/fuente) viajan pero al importar solo se aplican si el archivo existe.
fun Prefs.toProfileJson(): String = JSONObject().apply {
    put("app", "Music-lyrics"); put("version", 4); put("schema", 4)
    put("themeMode", themeMode.name); put("dynamicColor", dynamicColor)
    put("seedIndex", seedIndex); put("lyricsFontScale", lyricsFontScale.toDouble())
    put("roundCover", roundCover); put("shortFolders", shortFolders)
    put("buttonShape", buttonShape); put("fontStyle", fontStyle); put("cornerStyle", cornerStyle)
    put("customColorEnabled", customColorEnabled)
    put("customColorArgb", customColorArgb)
    put("customColorHex", "#%08X".format(customColorArgb))
    put("backgroundStyle", backgroundStyle); put("surfaceAlpha", surfaceAlpha.toDouble())
    put("controlSize", controlSize); put("playerLayout", playerLayout)
    put("animationMode", animationMode); put("swipeGestures", swipeGestures)
    put("doubleTapGesture", doubleTapGesture); put("libraryGrid", libraryGrid)
    put("libraryCoverSize", libraryCoverSize)
    put("lyricsMode", lyricsMode); put("lyricsCurrentSp", lyricsCurrentSp.toDouble())
    put("lyricsPrevSp", lyricsPrevSp.toDouble()); put("lyricsNextSp", lyricsNextSp.toDouble())
    put("lyricsWeight", lyricsWeight); put("lyricsLineSpacing", lyricsLineSpacing.toDouble())
    put("lyricsAlign", lyricsAlign); put("lyricsMarginDp", lyricsMarginDp)
    put("lyricsColorCurrent", lyricsColorCurrent); put("lyricsColorPrev", lyricsColorPrev)
    put("lyricsColorNext", lyricsColorNext); put("lyricsColorHighlight", lyricsColorHighlight)
    put("lyricsShadow", lyricsShadow); put("lyricsOutline", lyricsOutline)
    put("lyricsPinchZoom", lyricsPinchZoom); put("lyricsSwipeSong", lyricsSwipeSong)
    put("lyricsDoubleTapPause", lyricsDoubleTapPause)
    put("lyricsTapControls", lyricsTapControls)
    put("lyricsAutoHideControls", lyricsAutoHideControls)
    put("identity", identity); put("useCustomTheme", useCustomTheme)
    put("themePrimary", themePrimary); put("themeSecondary", themeSecondary)
    put("themeAccent", themeAccent); put("themeBackground", themeBackground)
    put("themeSurface", themeSurface); put("themeCard", themeCard)
    put("themeButton", themeButton); put("themeText", themeText)
    put("themeIcon", themeIcon); put("themeBar", themeBar); put("themeBorder", themeBorder)
    put("gradientStart", gradientStart); put("gradientEnd", gradientEnd)
    put("bgLibraryStyle", bgLibraryStyle); put("bgLyricsStyle", bgLyricsStyle)
    put("bgDarken", bgDarken.toDouble()); put("bgBlurDp", bgBlurDp)
    put("coverShape", coverShape); put("coverScale", coverScale.toDouble())
    put("controlSpacing", controlSpacing); put("showShuffleRepeat", showShuffleRepeat)
    put("progressStyle", progressStyle); put("fontScaleGlobal", fontScaleGlobal.toDouble())
    put("fontWeightGlobal", fontWeightGlobal); put("letterSpacingEm", letterSpacingEm.toDouble())
    put("animationSpeed", animationSpeed.toDouble())
    put("animationIntensity", animationIntensity.toDouble())
    put("libraryColumns", libraryColumns); put("libraryDensity", libraryDensity)
    put("librarySort", librarySort); put("libraryCardStyle", libraryCardStyle)
    put("showTabFolders", showTabFolders); put("showTabAlbums", showTabAlbums)
    put("showTabArtists", showTabArtists)
    put("playerDesignId", playerDesignId); put("visualizerStyle", visualizerStyle)
    put("visualizerSensitivity", visualizerSensitivity.toDouble())
    put("visualizerBarCount", visualizerBarCount)
    put("visualizerHeightDp", visualizerHeightDp)
    put("visualizerSizeScale", visualizerSizeScale.toDouble())
    put("visualizerAlpha", visualizerAlpha.toDouble())
    put("visualizerIntensity", visualizerIntensity.toDouble())
    put("visualizerFallSpeed", visualizerFallSpeed.toDouble())
    put("visualizerSmoothing", visualizerSmoothing.toDouble())
    put("visualizerUseThemeColor", visualizerUseThemeColor)
    put("visualizerColorArgb", visualizerColorArgb)
    put("visualizerShowPeakCaps", visualizerShowPeakCaps)
    // V4 persistencia completa: carpetas, EQ/DSP, reproducción y rutas.
    put("onlySelectedFolders", onlySelectedFolders)
    put("excludedFolders", JSONArray(excludedFolders.toList()))
    put("includedFolders", JSONArray(includedFolders.toList()))
    put("eqEnabled", eqEnabled); put("eqPreset", eqPreset)
    put("eqBandsMb", JSONArray(eqBandsMb))
    put("bassBoost", bassBoost); put("virtualizer", virtualizer)
    put("loudnessMb", loudnessMb); put("eqParametric", eqParametric)
    put("parametricBands", parametricBands)
    put("customBackgroundPath", customBackgroundPath)
    put("dspEnabled", dspEnabled); put("dspPreampMb", dspPreampMb)
    put("dspBassMb", dspBassMb); put("dspTrebleMb", dspTrebleMb)
    put("dspBalance", dspBalance); put("dspWidth", dspWidth)
    put("dspCrossfeed", dspCrossfeed); put("dspCompressor", dspCompressor)
    put("dspLimiter", dspLimiter); put("dspNormalize", dspNormalize)
    put("dspFirEnabled", dspFirEnabled); put("dspFirCutoffKhz", dspFirCutoffKhz)
    put("crossfadeSec", crossfadeSec); put("replayGainMode", replayGainMode)
    put("fadeMs", fadeMs); put("playbackSpeed", playbackSpeed.toDouble())
    put("lyricsOffsetMs", lyricsOffsetMs)
    put("visualizerEnabled", visualizerEnabled)
    put("resumeEnabled", resumeEnabled)
    put("importedFontPath", importedFontPath)
    put("screenOverridesJson", screenOverridesJson)
    put("componentOverridesJson", componentOverridesJson)
    put("playerBlocksJson", playerBlocksJson)
}.toString(2)

fun Prefs.applyProfileJson(raw: String): Prefs? = runCatching {
    val o = JSONObject(raw.trim())
    // V4: validación de esquema; perfiles viejos (v<=3) siguen entrando.
    val appTag = o.optString("app", "Music-lyrics")
    require(appTag == "Music-lyrics") { "Perfil de otra app: $appTag" }
    val schema = o.optInt("schema", o.optInt("version", 1))
    require(schema in 1..4) { "Esquema de perfil no soportado: $schema" }
    val hex = o.optString("customColorHex", "").removePrefix("#")
    fun strSet(key: String, cur: Set<String>): Set<String> =
        o.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { v -> v.isNotBlank() } }.toSet() } ?: cur
    fun intList(key: String, cur: List<Int>): List<Int> =
        o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: cur
    fun localPath(key: String, cur: String): String =
        o.optString(key, cur).takeIf { it.isNotBlank() && File(it).exists() } ?: cur
    copy(
        themeMode = runCatching { ThemeMode.valueOf(o.optString("themeMode", themeMode.name)) }.getOrDefault(themeMode),
        dynamicColor = o.optBoolean("dynamicColor", dynamicColor),
        seedIndex = o.optInt("seedIndex", seedIndex).coerceIn(0, 6),
        lyricsFontScale = o.optDouble("lyricsFontScale", lyricsFontScale.toDouble()).toFloat().coerceIn(0.7f, 1.6f),
        roundCover = o.optBoolean("roundCover", roundCover),
        shortFolders = o.optBoolean("shortFolders", shortFolders),
        buttonShape = o.optInt("buttonShape", buttonShape).coerceIn(0, 2),
        fontStyle = o.optInt("fontStyle", fontStyle).coerceIn(0, 3),
        cornerStyle = o.optInt("cornerStyle", cornerStyle).coerceIn(0, 2),
        customColorEnabled = o.optBoolean("customColorEnabled", customColorEnabled),
        customColorArgb = if (o.has("customColorArgb")) o.optInt("customColorArgb", customColorArgb)
            else if (hex.length == 8) hex.toLongOrNull(16)?.toInt() ?: customColorArgb
            else if (hex.length == 6) (0xFF000000L or (hex.toLongOrNull(16) ?: 0)).toInt()
            else customColorArgb,
        backgroundStyle = o.optInt("backgroundStyle", backgroundStyle).coerceIn(0, 4)
            .let { if (it == 4 && customBackgroundPath.isBlank()) 0 else it },
        surfaceAlpha = o.optDouble("surfaceAlpha", surfaceAlpha.toDouble()).toFloat().coerceIn(0.4f, 1f),
        controlSize = o.optInt("controlSize", controlSize).coerceIn(0, 2),
        playerLayout = o.optInt("playerLayout", playerLayout).coerceIn(0, 2),
        animationMode = o.optInt("animationMode", animationMode).coerceIn(0, 2),
        swipeGestures = o.optBoolean("swipeGestures", swipeGestures),
        doubleTapGesture = o.optBoolean("doubleTapGesture", doubleTapGesture),
        libraryGrid = o.optBoolean("libraryGrid", libraryGrid),
        libraryCoverSize = o.optInt("libraryCoverSize", libraryCoverSize).coerceIn(0, 2),
        lyricsMode = o.optInt("lyricsMode", lyricsMode).coerceIn(0, 6),
        lyricsCurrentSp = o.optDouble("lyricsCurrentSp", lyricsCurrentSp.toDouble()).toFloat().coerceIn(16f, 72f),
        lyricsPrevSp = o.optDouble("lyricsPrevSp", lyricsPrevSp.toDouble()).toFloat().coerceIn(12f, 48f),
        lyricsNextSp = o.optDouble("lyricsNextSp", lyricsNextSp.toDouble()).toFloat().coerceIn(12f, 48f),
        lyricsWeight = o.optInt("lyricsWeight", lyricsWeight).coerceIn(400, 900),
        lyricsLineSpacing = o.optDouble("lyricsLineSpacing", lyricsLineSpacing.toDouble()).toFloat().coerceIn(0.9f, 1.8f),
        lyricsAlign = o.optInt("lyricsAlign", lyricsAlign).coerceIn(0, 2),
        lyricsMarginDp = o.optInt("lyricsMarginDp", lyricsMarginDp).coerceIn(0, 64),
        lyricsColorCurrent = o.optInt("lyricsColorCurrent", lyricsColorCurrent),
        lyricsColorPrev = o.optInt("lyricsColorPrev", lyricsColorPrev),
        lyricsColorNext = o.optInt("lyricsColorNext", lyricsColorNext),
        lyricsColorHighlight = o.optInt("lyricsColorHighlight", lyricsColorHighlight),
        lyricsShadow = o.optBoolean("lyricsShadow", lyricsShadow),
        lyricsOutline = o.optBoolean("lyricsOutline", lyricsOutline),
        lyricsPinchZoom = o.optBoolean("lyricsPinchZoom", lyricsPinchZoom),
        lyricsSwipeSong = o.optBoolean("lyricsSwipeSong", lyricsSwipeSong),
        lyricsDoubleTapPause = o.optBoolean("lyricsDoubleTapPause", lyricsDoubleTapPause),
        lyricsTapControls = o.optBoolean("lyricsTapControls", lyricsTapControls),
        lyricsAutoHideControls = o.optBoolean("lyricsAutoHideControls", lyricsAutoHideControls),
        identity = o.optInt("identity", identity).coerceIn(0, 2),
        useCustomTheme = o.optBoolean("useCustomTheme", useCustomTheme),
        themePrimary = o.optInt("themePrimary", themePrimary),
        themeSecondary = o.optInt("themeSecondary", themeSecondary),
        themeAccent = o.optInt("themeAccent", themeAccent),
        themeBackground = o.optInt("themeBackground", themeBackground),
        themeSurface = o.optInt("themeSurface", themeSurface),
        themeCard = o.optInt("themeCard", themeCard),
        themeButton = o.optInt("themeButton", themeButton),
        themeText = o.optInt("themeText", themeText),
        themeIcon = o.optInt("themeIcon", themeIcon),
        themeBar = o.optInt("themeBar", themeBar),
        themeBorder = o.optInt("themeBorder", themeBorder),
        gradientStart = o.optInt("gradientStart", gradientStart),
        gradientEnd = o.optInt("gradientEnd", gradientEnd),
        bgLibraryStyle = o.optInt("bgLibraryStyle", bgLibraryStyle).coerceIn(0, 3),
        bgLyricsStyle = o.optInt("bgLyricsStyle", bgLyricsStyle).coerceIn(0, 3),
        bgDarken = o.optDouble("bgDarken", bgDarken.toDouble()).toFloat().coerceIn(0f, 0.9f),
        bgBlurDp = o.optInt("bgBlurDp", bgBlurDp).coerceIn(0, 80),
        coverShape = o.optInt("coverShape", coverShape).coerceIn(0, 3),
        coverScale = o.optDouble("coverScale", coverScale.toDouble()).toFloat().coerceIn(0.6f, 1f),
        controlSpacing = o.optInt("controlSpacing", controlSpacing).coerceIn(0, 32),
        showShuffleRepeat = o.optBoolean("showShuffleRepeat", showShuffleRepeat),
        progressStyle = o.optInt("progressStyle", progressStyle).coerceIn(0, 2),
        fontScaleGlobal = o.optDouble("fontScaleGlobal", fontScaleGlobal.toDouble()).toFloat().coerceIn(0.8f, 1.4f),
        fontWeightGlobal = o.optInt("fontWeightGlobal", fontWeightGlobal).coerceIn(300, 800),
        letterSpacingEm = o.optDouble("letterSpacingEm", letterSpacingEm.toDouble()).toFloat().coerceIn(-0.02f, 0.12f),
        animationSpeed = o.optDouble("animationSpeed", animationSpeed.toDouble()).toFloat().coerceIn(0.25f, 2.5f),
        animationIntensity = o.optDouble("animationIntensity", animationIntensity.toDouble()).toFloat().coerceIn(0f, 1.5f),
        libraryColumns = o.optInt("libraryColumns", libraryColumns).coerceIn(0, 4),
        libraryDensity = o.optInt("libraryDensity", libraryDensity).coerceIn(0, 2),
        librarySort = o.optInt("librarySort", librarySort).coerceIn(0, 3),
        libraryCardStyle = o.optInt("libraryCardStyle", libraryCardStyle).coerceIn(0, 2),
        showTabFolders = o.optBoolean("showTabFolders", showTabFolders),
        showTabAlbums = o.optBoolean("showTabAlbums", showTabAlbums),
        showTabArtists = o.optBoolean("showTabArtists", showTabArtists),
        playerDesignId = o.optInt("playerDesignId", playerDesignId).coerceIn(0, 10),
        visualizerStyle = o.optInt("visualizerStyle", visualizerStyle).coerceIn(0, 8),
        visualizerSensitivity = o.optDouble("visualizerSensitivity", visualizerSensitivity.toDouble()).toFloat().coerceIn(0.2f, 3f),
        visualizerBarCount = o.optInt("visualizerBarCount", visualizerBarCount).coerceIn(4, 64),
        visualizerHeightDp = o.optInt("visualizerHeightDp", visualizerHeightDp).coerceIn(24, 240),
        visualizerSizeScale = o.optDouble("visualizerSizeScale", visualizerSizeScale.toDouble()).toFloat().coerceIn(0.4f, 2.5f),
        visualizerAlpha = o.optDouble("visualizerAlpha", visualizerAlpha.toDouble()).toFloat().coerceIn(0f, 1f),
        visualizerIntensity = o.optDouble("visualizerIntensity", visualizerIntensity.toDouble()).toFloat().coerceIn(0f, 2f),
        visualizerFallSpeed = o.optDouble("visualizerFallSpeed", visualizerFallSpeed.toDouble()).toFloat().coerceIn(0f, 1f),
        visualizerSmoothing = o.optDouble("visualizerSmoothing", visualizerSmoothing.toDouble()).toFloat().coerceIn(0f, 1f),
        visualizerUseThemeColor = o.optBoolean("visualizerUseThemeColor", visualizerUseThemeColor),
        visualizerColorArgb = o.optInt("visualizerColorArgb", visualizerColorArgb),
        visualizerShowPeakCaps = o.optBoolean("visualizerShowPeakCaps", visualizerShowPeakCaps),
        onlySelectedFolders = o.optBoolean("onlySelectedFolders", onlySelectedFolders),
        excludedFolders = strSet("excludedFolders", excludedFolders),
        includedFolders = strSet("includedFolders", includedFolders),
        eqEnabled = o.optBoolean("eqEnabled", eqEnabled),
        eqPreset = o.optString("eqPreset", eqPreset),
        eqBandsMb = intList("eqBandsMb", eqBandsMb),
        bassBoost = o.optInt("bassBoost", bassBoost).coerceIn(0, 1000),
        virtualizer = o.optInt("virtualizer", virtualizer).coerceIn(0, 1000),
        loudnessMb = o.optInt("loudnessMb", loudnessMb).coerceIn(-3000, 3000),
        eqParametric = o.optBoolean("eqParametric", eqParametric),
        parametricBands = o.optString("parametricBands", parametricBands),
        customBackgroundPath = localPath("customBackgroundPath", customBackgroundPath),
        dspEnabled = o.optBoolean("dspEnabled", dspEnabled),
        dspPreampMb = o.optInt("dspPreampMb", dspPreampMb).coerceIn(-2400, 2400),
        dspBassMb = o.optInt("dspBassMb", dspBassMb).coerceIn(-2400, 2400),
        dspTrebleMb = o.optInt("dspTrebleMb", dspTrebleMb).coerceIn(-2400, 2400),
        dspBalance = o.optInt("dspBalance", dspBalance).coerceIn(-100, 100),
        dspWidth = o.optInt("dspWidth", dspWidth).coerceIn(0, 200),
        dspCrossfeed = o.optInt("dspCrossfeed", dspCrossfeed).coerceIn(0, 100),
        dspCompressor = o.optInt("dspCompressor", dspCompressor).coerceIn(0, 100),
        dspLimiter = o.optBoolean("dspLimiter", dspLimiter),
        dspNormalize = o.optBoolean("dspNormalize", dspNormalize),
        dspFirEnabled = o.optBoolean("dspFirEnabled", dspFirEnabled),
        dspFirCutoffKhz = o.optInt("dspFirCutoffKhz", dspFirCutoffKhz).coerceIn(8, 20),
        crossfadeSec = o.optInt("crossfadeSec", crossfadeSec).coerceIn(0, 12),
        replayGainMode = o.optInt("replayGainMode", replayGainMode).coerceIn(0, 2),
        fadeMs = o.optInt("fadeMs", fadeMs).coerceIn(0, 5000),
        playbackSpeed = o.optDouble("playbackSpeed", playbackSpeed.toDouble()).toFloat().coerceIn(0.5f, 2f),
        lyricsOffsetMs = o.optInt("lyricsOffsetMs", lyricsOffsetMs).coerceIn(-10000, 10000),
        visualizerEnabled = o.optBoolean("visualizerEnabled", visualizerEnabled),
        resumeEnabled = o.optBoolean("resumeEnabled", resumeEnabled),
        importedFontPath = localPath("importedFontPath", importedFontPath),
        screenOverridesJson = o.optString("screenOverridesJson", screenOverridesJson)
            .takeIf { runCatching { JSONObject(it) }.isSuccess } ?: screenOverridesJson,
        componentOverridesJson = o.optString("componentOverridesJson", componentOverridesJson)
            .takeIf { runCatching { JSONObject(it) }.isSuccess } ?: componentOverridesJson,
        // Bloque 2: perfil v4 sin el campo conserva la composición actual;
        // con el campo se valida/canonicaliza (ids desconocidos fuera).
        playerBlocksJson = if (o.has("playerBlocksJson")) {
            canonicalPlayerBlocksJson(o.optString("playerBlocksJson", playerBlocksJson))
                ?: playerBlocksJson
        } else playerBlocksJson,
    )
}.getOrNull()
