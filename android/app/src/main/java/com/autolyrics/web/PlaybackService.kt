package com.autolyrics.web

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import android.widget.Toast
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Servicio de reproducción (Media3). Desde la Fase 6 es
 * MediaLibraryService: además de la sesión (notificación, Bluetooth,
 * controles), expone la biblioteca navegable para Android Auto
 * (raíz -> canciones). Falta probarlo en un coche/Android Auto real;
 * la plantilla de biblioteca es la estándar de Media3.
 */
class PlaybackService : MediaLibraryService() {
    private var mediaSession: MediaLibrarySession? = null
    private var deviceCallback: AudioDeviceCallback? = null
    // V4: caché de biblioteca para Android Auto (antes loadSongs completo
    // en cada onGetChildren/onAddMediaItems).
    @Volatile private var cachedSongs: List<Song>? = null
    @Volatile private var cachedAtMs: Long = 0
    private fun songsCached(): List<Song> {
        val now = System.currentTimeMillis()
        val hit = cachedSongs
        if (hit != null && now - cachedAtMs < 60_000) return hit
        val fresh = runCatching { loadSongs(this) }.getOrDefault(emptyList())
        cachedSongs = fresh; cachedAtMs = now
        return fresh
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("Music-lyrics")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build(),
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (parentId != ROOT_ID) {
                return Futures.immediateFuture(
                    LibraryResult.ofItemList(ImmutableList.of(), params),
                )
            }
            val prefs = PrefsStore(this@PlaybackService).load()
            val songs = songsCached()
                .filter { prefs.isFolderUsed(it.folder) }
            val from = (page * pageSize).coerceIn(0, songs.size)
            val to = (from + pageSize).coerceIn(from, songs.size)
            val items = songs.subList(from, to).map { song -> song.toMediaItem() }
            return Futures.immediateFuture(
                LibraryResult.ofItemList(ImmutableList.copyOf(items), params),
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            // Android Auto manda solo el mediaId: se resuelve el Uri real.
            val songs = songsCached()
                .associateBy { it.id.toString() }
            val resolved = mediaItems.map { item ->
                val song = songs[item.mediaId]
                if (song != null && item.localConfiguration == null) {
                    song.toMediaItem()
                } else {
                    item
                }
            }
            return Futures.immediateFuture(resolved)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            // V4: reanudación desde notificación/Android Auto sin Activity.
            val store = PrefsStore(this@PlaybackService)
            val resume = store.loadResume()
            val byId = songsCached().associateBy { it.id }
            val restored = resume?.first?.mapNotNull { byId[it] }.orEmpty()
            if (restored.isEmpty()) {
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0),
                )
            }
            val index = (resume?.second ?: 0).coerceIn(0, restored.lastIndex)
            val pos = resume?.third ?: 0L
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    restored.map { it.toMediaItem() }, index, pos,
                ),
            )
        }
    }

    private fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .build(),
        )
        .build()

    override fun onCreate() {
        super.onCreate()
        // Motor DSP propio como AudioProcessor; apagado = bypass total.
        DspState.refresh(PrefsStore(this).load())
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(DspAudioProcessor()))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Fase 5: perfil según la salida actual y cambio automático
        // al conectar/desconectar audífonos, Bluetooth o DAC USB.
        val initialPrefs = OutputDetector.syncProfile(this)
        deviceCallback = OutputDetector.register(this) { }
        // Efectos de audio (ecualizador, graves, espacial, loudness)
        AudioFx.attach(player.audioSessionId, initialPrefs)
        player.setPlaybackSpeed(initialPrefs.playbackSpeed.coerceIn(0.5f, 2.0f))
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioFx.attach(audioSessionId, PrefsStore(this@PlaybackService).load())
            }

            override fun onPlayerError(error: PlaybackException) {
                // V4 P0 servicio: error visible y salto, también sin UI
                // (notificación/Bluetooth/Android Auto).
                Toast.makeText(
                    this@PlaybackService,
                    "No se pudo reproducir: ${error.errorCodeName}. Saltando.",
                    Toast.LENGTH_LONG,
                ).show()
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem(); player.prepare(); player.play()
                } else {
                    player.pause()
                }
            }
        })
        mediaSession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        deviceCallback?.let { OutputDetector.unregister(this, it) }
        AudioFx.release()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        private const val ROOT_ID = "root"
    }
}
