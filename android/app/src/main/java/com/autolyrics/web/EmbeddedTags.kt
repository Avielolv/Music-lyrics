package com.autolyrics.web

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset

/**
 * Letras y ReplayGain incrustados en el propio archivo (Fase 6).
 *
 * Parser propio ligero, sin dependencias:
 *  - ID3v2.2/2.3/2.4 (MP3 y similares): USLT (sin sincronía),
 *    SYLT (sincronizadas con marcas en ms) y TXXX REPLAYGAIN_*.
 *  - Vorbis comment: FLAC (bloque 4), OGG Vorbis (\x03vorbis) y
 *    Opus (OpusTags): LYRICS / UNSYNCEDLYRICS / SYNCEDLYRICS y
 *    REPLAYGAIN_TRACK_GAIN / REPLAYGAIN_ALBUM_GAIN (+ peak).
 *  - MP4/M4A: átomo ©lyr en moov/udta/meta/ilst y freeform ---- con
 *    replaygain_track_gain / replaygain_album_gain.
 *
 * Si el archivo no se puede abrir por ruta, se lee por el Uri de
 * MediaStore (primeros MB; en MP4 con moov al final puede no bastar,
 * por eso se prefiere la ruta real cuando existe).
 */
data class EmbeddedTags(
    val syncedLyrics: List<LyricLine> = emptyList(),
    val plainLyrics: String? = null,
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val replayGainPeak: Float? = null,
) {
    val hasLyrics: Boolean get() = syncedLyrics.isNotEmpty() || !plainLyrics.isNullOrBlank()
}

fun readEmbeddedTags(context: Context, song: Song): EmbeddedTags {
    val bytes = readTagBytes(context, song) ?: return EmbeddedTags()
    return runCatching { parseEmbeddedTags(bytes) }.getOrDefault(EmbeddedTags())
}

private fun readTagBytes(context: Context, song: Song): ByteArray? {
    val maxBytes = 12 * 1024 * 1024
    // Ruta real: permite leer cabecera y, en MP4, buscar el moov aunque
    // esté al final del archivo.
    if (song.path.isNotBlank()) {
        runCatching {
            val file = File(song.path)
            if (file.canRead()) {
                if (file.length() <= maxBytes) return file.readBytes()
                RandomAccessFile(file, "r").use { raf ->
                    val head = ByteArray(2 * 1024 * 1024)
                    raf.readFully(head)
                    // Si es MP4 y el moov no está en la cabecera, se
                    // concatena también la cola del archivo.
                    val tailSize = 8 * 1024 * 1024
                    val tail = ByteArray(tailSize)
                    raf.seek(file.length() - tailSize)
                    raf.readFully(tail)
                    return head + tail
                }
            }
        }
    }
    return runCatching {
        context.contentResolver.openInputStream(song.uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (out.size() < maxBytes) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, minOf(n, maxBytes - out.size()))
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        }
    }.getOrNull()
}

fun parseEmbeddedTags(b: ByteArray): EmbeddedTags {
    if (b.size < 16) return EmbeddedTags()
    return when {
        b.startsWith("ID3") -> parseId3(b)
        b.startsWith("fLaC") -> parseFlac(b)
        b.startsWith("OggS") -> parseOgg(b)
        b.size > 8 && b.ascii(4, 4) == "ftyp" -> parseMp4(b)
        else -> EmbeddedTags()
    }
}

// ── Utilidades ───────────────────────────────────────────────────────────────

private fun ByteArray.startsWith(s: String): Boolean =
    size >= s.length && ascii(0, s.length) == s

private fun ByteArray.ascii(off: Int, len: Int): String =
    if (off + len <= size) String(this, off, len, Charsets.US_ASCII) else ""

private fun ByteArray.u8(off: Int): Int = if (off in indices) this[off].toInt() and 0xFF else 0

private fun ByteArray.be32(off: Int): Long =
    (u8(off).toLong() shl 24) or (u8(off + 1).toLong() shl 16) or
        (u8(off + 2).toLong() shl 8) or u8(off + 3).toLong()

private fun ByteArray.le32(off: Int): Long =
    u8(off).toLong() or (u8(off + 1).toLong() shl 8) or
        (u8(off + 2).toLong() shl 16) or (u8(off + 3).toLong() shl 24)

private fun parseGainDb(raw: String?): Float? =
    raw?.trim()?.removeSuffix("dB")?.removeSuffix("db")?.trim()?.toFloatOrNull()
        ?.takeIf { it in -60f..60f }

/** Decodifica texto ID3 según su byte de codificación. */
private fun decodeId3Text(b: ByteArray, off: Int, len: Int, encoding: Int): String {
    if (len <= 0 || off >= b.size) return ""
    val end = minOf(off + len, b.size)
    val charset: Charset = when (encoding) {
        1 -> Charsets.UTF_16 // con BOM
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }
    return String(b, off, end - off, charset).trim('\u0000', ' ', '\n', '\r', '\t')
}

/** Salta una cadena terminada en nulo (simple o doble según codificación). */
private fun skipTerminated(b: ByteArray, start: Int, end: Int, encoding: Int): Int {
    var i = start
    if (encoding == 1 || encoding == 2) {
        while (i + 1 < end && !(b[i].toInt() == 0 && b[i + 1].toInt() == 0)) i += 2
        return minOf(i + 2, end)
    }
    while (i < end && b[i].toInt() != 0) i++
    return minOf(i + 1, end)
}

// ── ID3v2 ────────────────────────────────────────────────────────────────────

private fun parseId3(b: ByteArray): EmbeddedTags {
    val major = b.u8(3)
    val flags = b.u8(5)
    var size = ((b.u8(6) and 0x7F) shl 21) or ((b.u8(7) and 0x7F) shl 14) or
        ((b.u8(8) and 0x7F) shl 7) or (b.u8(9) and 0x7F)
    var pos = 10
    if (flags and 0x40 != 0 && major >= 3) { // cabecera extendida
        val extSize = if (major == 4) {
            ((b.u8(pos) and 0x7F) shl 21) or ((b.u8(pos + 1) and 0x7F) shl 14) or
                ((b.u8(pos + 2) and 0x7F) shl 7) or (b.u8(pos + 3) and 0x7F)
        } else b.be32(pos).toInt() + 4
        pos += extSize.coerceAtLeast(0)
    }
    val tagEnd = minOf(10 + size, b.size)
    var plain: String? = null
    var synced: List<LyricLine> = emptyList()
    var trackGain: Float? = null
    var albumGain: Float? = null
    var peak: Float? = null

    val idLen = if (major == 2) 3 else 4
    val headerLen = if (major == 2) 6 else 10
    while (pos + headerLen <= tagEnd) {
        val id = b.ascii(pos, idLen)
        if (id.isBlank() || id[0].code == 0) break
        val frameSize = when (major) {
            2 -> (b.u8(pos + 3) shl 16) or (b.u8(pos + 4) shl 8) or b.u8(pos + 5)
            4 -> ((b.u8(pos + 4) and 0x7F) shl 21) or ((b.u8(pos + 5) and 0x7F) shl 14) or
                ((b.u8(pos + 6) and 0x7F) shl 7) or (b.u8(pos + 7) and 0x7F)
            else -> b.be32(pos + 4).toInt()
        }
        val data = pos + headerLen
        val frameEnd = minOf(data + frameSize, tagEnd)
        if (frameSize <= 0 || data >= tagEnd) break
        when (id) {
            "USLT", "ULT" -> if (plain == null && frameSize > 4) {
                val enc = b.u8(data)
                val textStart = skipTerminated(b, data + 4, frameEnd, enc)
                plain = decodeId3Text(b, textStart, frameEnd - textStart, enc)
                    .takeIf { it.isNotBlank() }
            }
            "SYLT", "SLT" -> if (synced.isEmpty() && frameSize > 6) {
                val enc = b.u8(data)
                val timestampFormat = b.u8(data + 4) // 2 = milisegundos
                var p = skipTerminated(b, data + 6, frameEnd, enc)
                val lines = mutableListOf<LyricLine>()
                while (p < frameEnd) {
                    val textEnd = skipTerminated(b, p, frameEnd, enc)
                    val termLen = if (enc == 1 || enc == 2) 2 else 1
                    val text = decodeId3Text(b, p, textEnd - termLen - p, enc)
                    if (textEnd + 4 > frameEnd) break
                    val stamp = b.be32(textEnd)
                    // Formato 1 = frames MPEG: no convertible sin bitrate;
                    // se ignora la sincronía y queda el texto.
                    if (timestampFormat == 2) lines += LyricLine(stamp, text)
                    p = textEnd + 4
                }
                if (lines.isNotEmpty()) synced = lines.sortedBy { it.timeMs }
                else if (plain == null) {
                    // SYLT sin ms: rescatar solo el texto
                    plain = null
                }
            }
            "TXXX", "TXX" -> if (frameSize > 1) {
                val enc = b.u8(data)
                val descEnd = skipTerminated(b, data + 1, frameEnd, enc)
                val termLen = if (enc == 1 || enc == 2) 2 else 1
                val desc = decodeId3Text(b, data + 1, descEnd - termLen - (data + 1), enc)
                    .uppercase()
                val value = decodeId3Text(b, descEnd, frameEnd - descEnd, enc)
                when (desc) {
                    "REPLAYGAIN_TRACK_GAIN" -> trackGain = parseGainDb(value)
                    "REPLAYGAIN_ALBUM_GAIN" -> albumGain = parseGainDb(value)
                    "REPLAYGAIN_TRACK_PEAK", "REPLAYGAIN_ALBUM_PEAK" ->
                        peak = value.toFloatOrNull()
                    "LYRICS", "UNSYNCEDLYRICS" ->
                        if (plain == null) plain = value.takeIf { it.isNotBlank() }
                }
            }
        }
        pos = data + frameSize
    }
    return EmbeddedTags(synced, plain, trackGain, albumGain, peak)
}

// ── Vorbis comment (FLAC / OGG / Opus) ───────────────────────────────────────

private fun parseVorbisComment(b: ByteArray, start: Int): EmbeddedTags {
    var pos = start
    if (pos + 4 > b.size) return EmbeddedTags()
    val vendorLen = b.le32(pos).toInt(); pos += 4 + vendorLen
    if (pos + 4 > b.size || vendorLen < 0) return EmbeddedTags()
    val count = b.le32(pos).toInt(); pos += 4
    if (count !in 0..10_000) return EmbeddedTags()
    var plain: String? = null
    var syncedText: String? = null
    var trackGain: Float? = null
    var albumGain: Float? = null
    var peak: Float? = null
    repeat(count) {
        if (pos + 4 > b.size) return@repeat
        val len = b.le32(pos).toInt(); pos += 4
        if (len < 0 || pos + len > b.size) return@repeat
        val entry = String(b, pos, len, Charsets.UTF_8)
        pos += len
        val eq = entry.indexOf('=')
        if (eq <= 0) return@repeat
        val key = entry.substring(0, eq).uppercase()
        val value = entry.substring(eq + 1)
        when (key) {
            "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS" ->
                if (plain == null) plain = value.takeIf { it.isNotBlank() }
            "SYNCEDLYRICS", "SYNCED LYRICS" ->
                if (syncedText == null) syncedText = value.takeIf { it.isNotBlank() }
            "REPLAYGAIN_TRACK_GAIN" -> trackGain = parseGainDb(value)
            "REPLAYGAIN_ALBUM_GAIN" -> albumGain = parseGainDb(value)
            "REPLAYGAIN_TRACK_PEAK", "REPLAYGAIN_ALBUM_PEAK" ->
                peak = value.toFloatOrNull()
        }
    }
    val synced = syncedText?.let { parseLrc(it) }.orEmpty()
    // Muchas LYRICS de FLAC/OGG traen marcas LRC dentro: se aprovechan.
    val plainSynced = if (synced.isEmpty()) plain?.let { parseLrc(it) }.orEmpty() else emptyList()
    return EmbeddedTags(
        syncedLyrics = synced.ifEmpty { plainSynced },
        plainLyrics = plain,
        replayGainTrackDb = trackGain,
        replayGainAlbumDb = albumGain,
        replayGainPeak = peak,
    )
}

private fun parseFlac(b: ByteArray): EmbeddedTags {
    var pos = 4
    while (pos + 4 <= b.size) {
        val last = b.u8(pos) and 0x80 != 0
        val type = b.u8(pos) and 0x7F
        val len = (b.u8(pos + 1) shl 16) or (b.u8(pos + 2) shl 8) or b.u8(pos + 3)
        if (type == 4) return parseVorbisComment(b, pos + 4)
        pos += 4 + len
        if (last || len < 0) break
    }
    return EmbeddedTags()
}

private fun parseOgg(b: ByteArray): EmbeddedTags {
    // Reensambla los primeros paquetes OGG buscando la cabecera de
    // comentarios Vorbis/Opus (suele ser el segundo paquete).
    var pos = 0
    val packet = java.io.ByteArrayOutputStream()
    var packetsChecked = 0
    while (pos + 27 <= b.size && packetsChecked < 4) {
        if (b.ascii(pos, 4) != "OggS") break
        val segments = b.u8(pos + 26)
        if (pos + 27 + segments > b.size) break
        var dataPos = pos + 27 + segments
        for (i in 0 until segments) {
            val segLen = b.u8(pos + 27 + i)
            if (dataPos + segLen > b.size) break
            packet.write(b, dataPos, segLen)
            dataPos += segLen
            if (segLen < 255) {
                val p = packet.toByteArray()
                packet.reset()
                packetsChecked++
                when {
                    p.size > 7 && p[0].toInt() == 3 && p.ascii(1, 6) == "vorbis" ->
                        return parseVorbisComment(p, 7)
                    p.startsWith("OpusTags") -> return parseVorbisComment(p, 8)
                }
            }
        }
        pos = dataPos
    }
    return EmbeddedTags()
}

// ── MP4 / M4A ────────────────────────────────────────────────────────────────

private fun parseMp4(b: ByteArray): EmbeddedTags {
    var plain: String? = null
    var trackGain: Float? = null
    var albumGain: Float? = null

    fun boxText(start: Int, end: Int): String? {
        // Dentro de un átomo de metadatos va un sub-átomo "data":
        // tamaño(4) + "data"(4) + tipo(4) + locale(4) + texto.
        var p = start
        while (p + 8 <= end) {
            val size = b.be32(p).toInt()
            if (size < 8 || p + size > end + 8) break
            if (b.ascii(p + 4, 4) == "data" && p + 16 <= end) {
                return String(b, p + 16, minOf(p + size, end) - (p + 16), Charsets.UTF_8)
                    .trim('\u0000').takeIf { it.isNotBlank() }
            }
            p += size
        }
        return null
    }

    fun walk(start: Int, end: Int, depth: Int) {
        if (depth > 6) return
        var p = start
        while (p + 8 <= end) {
            var size = b.be32(p)
            val type = b.ascii(p + 4, 4)
            var header = 8
            if (size == 1L) { // tamaño de 64 bits
                size = (b.be32(p + 8) shl 32) or b.be32(p + 12)
                header = 16
            } else if (size == 0L) {
                size = (end - p).toLong()
            }
            if (size < header || p + size > b.size + 8L) break
            val boxEnd = minOf(p + size.toInt(), end)
            when {
                type == "moov" || type == "udta" || type == "ilst" ->
                    walk(p + header, boxEnd, depth + 1)
                type == "meta" -> walk(p + header + 4, boxEnd, depth + 1)
                // ©lyr: el © es un solo byte 0xA9 en el átomo
                b.u8(p + 4) == 0xA9 && b.ascii(p + 5, 3) == "lyr" -> {
                    if (plain == null) plain = boxText(p + header, boxEnd)
                }
                type == "----" -> {
                    // Freeform: mean + name + data
                    var name: String? = null
                    var value: String? = null
                    var q = p + header
                    while (q + 8 <= boxEnd) {
                        val subSize = b.be32(q).toInt()
                        if (subSize < 8 || q + subSize > boxEnd + 8) break
                        when (b.ascii(q + 4, 4)) {
                            "name" -> name = String(
                                b, q + 12, minOf(q + subSize, boxEnd) - (q + 12),
                                Charsets.UTF_8,
                            ).trim('\u0000')
                            "data" -> value = String(
                                b, q + 16, minOf(q + subSize, boxEnd) - (q + 16),
                                Charsets.UTF_8,
                            ).trim('\u0000')
                        }
                        q += subSize
                    }
                    when (name?.lowercase()) {
                        "replaygain_track_gain" -> trackGain = parseGainDb(value)
                        "replaygain_album_gain" -> albumGain = parseGainDb(value)
                        "lyrics" -> if (plain == null) plain = value?.takeIf { it.isNotBlank() }
                    }
                }
            }
            p += size.toInt()
        }
    }
    walk(0, b.size, 0)
    val synced = plain?.let { parseLrc(it) }.orEmpty()
    return EmbeddedTags(synced, plain, trackGain, albumGain, null)
}
