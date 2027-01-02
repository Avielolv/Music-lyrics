package com.autolyrics.web

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.os.Bundle
import android.widget.Toast
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

/**
 * Servicio de reproducción (Media3). Desde la Fase 6 es
 * MediaLibraryService: además de la sesión (notificación, Bluetooth,
 * controles), expone la biblioteca navegable para Android Auto
 * (raíz -> canciones). Falta probarlo en un coche/Android Auto real;
 * la plantilla de biblioteca es la estándar de Media3.
 *
 * V4 P0 independencia del servicio: el crossfade (solape real con un
 * segundo ExoPlayer sin foco, o fundido si la siguiente no es
 * predecible), el temporizador de apagado (fundido de 10 s y pausa),
 * el volumen base de ReplayGain y el guardado de reanudación viven
 * aquí, no en MainActivity: sobreviven al cierre de la Activity y
 * funcionan igual desde notificación/Bluetooth/Android Auto. La UI
 * solo envía comandos de sesión personalizados (sleep/cancelar
 * crossfade) y lee el estado (minutos restantes, volumen base) de
 * los session extras.
 */
class PlaybackService : MediaLibraryService() {
    private var mediaSession: MediaLibrarySession? = null
    private var deviceCallback: AudioDeviceCallback? = null
    private var playerRef: ExoPlayer? = null

    // Alcance propio del servicio (hilo principal: ExoPlayer lo exige).
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // ── Estado del motor (antes en MainActivity) ──
    /** Volumen base según ReplayGain; la UI lo lee de session extras. */
    @Volatile private var baseVolume: Float = 1f
    private var sleepRemainingMin: Int = 0
    private var sleepJob: Job? = null
    private var crossfadeJob: Job? = null
    private var fadeJob: Job? = null
    private var secondaryPlayer: ExoPlayer? = null
    private var crossfadeDoneKey: String? = null
    /** Ventana tras la entrega del solape: los seek propios no cancelan. */
    private var handoffUntilMs: Long = 0
    private var replayGainJob: Job? = null
    private var replayGainKey: String? = null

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

    private fun stateExtras(): Bundle = Bundle().apply {
        putInt(KEY_SLEEP_REMAINING_MIN, sleepRemainingMin)
        putFloat(KEY_BASE_VOLUME, baseVolume)
    }

    private fun publishState() {
        mediaSession?.setSessionExtras(stateExtras())
    }

    // ── Temporizador de apagado ──
    private fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel(); sleepJob = null
        sleepRemainingMin = minutes.coerceAtLeast(0)
        publishState()
        if (minutes <= 0) return
        sleepJob = scope.launch {
            var remainingSec = minutes * 60
            while (remainingSec > 0) {
                delay(1000)
                remainingSec--
                val m = (remainingSec + 59) / 60
                if (m != sleepRemainingMin) {
                    sleepRemainingMin = m
                    publishState()
                }
            }
            // Apagado con fundido de 10 s y pausa, sin Activity.
            cancelCrossfade(restoreVolume = false)
            fadeVolumeTo(0f, 10_000)
            playerRef?.pause()
            playerRef?.volume = baseVolume
            sleepRemainingMin = 0
            publishState()
            sleepJob = null
        }
    }

    /** Fundido de volumen relativo al volumen base (ReplayGain). */
    private suspend fun fadeVolumeTo(targetFactor: Float, durationMs: Long) {
        val player = playerRef ?: return
        if (durationMs <= 0) {
            player.volume = (baseVolume * targetFactor).coerceIn(0f, 1f)
            return
        }
        val start = if (baseVolume > 0f) player.volume / baseVolume else 1f
        val steps = maxOf(1L, durationMs / 30)
        for (i in 1..steps) {
            val f = start + (targetFactor - start) * i / steps
            player.volume = (baseVolume * f).coerceIn(0f, 1f)
            delay(30)
        }
    }

    // ── Crossfade ──
    private fun cancelCrossfade(restoreVolume: Boolean = true, resetDone: Boolean = false) {
        crossfadeJob?.cancel(); crossfadeJob = null
        fadeJob?.cancel(); fadeJob = null
        secondaryPlayer?.run { stop(); release() }; secondaryPlayer = null
        if (resetDone) crossfadeDoneKey = null
        if (restoreVolume) playerRef?.volume = baseVolume
    }

    private fun startRealCrossfade(next: MediaItem, durationMs: Long, speed: Float) {
        val player = playerRef ?: return
        cancelCrossfade(restoreVolume = false)
        // Sin DSP propio en el secundario: el motor nativo es único
        // y compartir su estado entre dos pistas lo contaminaría.
        // La siguiente entra limpia durante el solape y al entregar
        // el principal ya suena con DSP/efectos como siempre.
        val second = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                false, // sin pedir foco: el principal lo conserva
            )
            .build()
        secondaryPlayer = second
        second.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // La siguiente no abrió en el secundario: se abandona
                // el solape y el principal sigue a volumen base; al
                // llegar, su propio onPlayerError avisa y salta.
                if (secondaryPlayer === second) cancelCrossfade()
            }
        })
        second.volume = 0f
        second.setMediaItem(next)
        second.setPlaybackSpeed(speed)
        second.prepare()
        second.play()
        val startedAt = System.currentTimeMillis()
        crossfadeJob = scope.launch {
            // Curva de potencia constante: coseno sale, seno entra.
            while (true) {
                val elapsed = System.currentTimeMillis() - startedAt
                val t = (elapsed.toFloat() / durationMs).coerceIn(0f, 1f)
                player.volume = (baseVolume * cos(t * Math.PI / 2)).toFloat().coerceIn(0f, 1f)
                second.volume = (baseVolume * sin(t * Math.PI / 2)).toFloat().coerceIn(0f, 1f)
                if (t >= 1f) break
                delay(30)
            }
            // Entrega: el principal salta a la siguiente ya avanzada
            // lo que duró el solape y el secundario se apaga.
            val advancedMs = ((System.currentTimeMillis() - startedAt) * speed).toLong()
            handoffUntilMs = System.currentTimeMillis() + 1000
            player.seekToNextMediaItem()
            player.seekTo(advancedMs)
            player.volume = baseVolume
            second.stop(); second.release()
            if (secondaryPlayer === second) secondaryPlayer = null
            crossfadeJob = null
        }
    }

    private fun startFadeCrossfade(outMs: Long, inMs: Long) {
        fadeJob?.cancel()
        fadeJob = scope.launch {
            fadeVolumeTo(0f, outMs)
            fadeVolumeTo(1f, inMs)
            fadeJob = null
        }
    }

    private fun isExotic(item: MediaItem): Boolean {
        // Formato que requiere FFmpeg: sin solape (fundido), como antes.
        // Si la cola ya trae el WAV decodificado, la extensión es .wav
        // y el solape sí procede.
        val uri = item.localConfiguration?.uri
        val ext = uri?.lastPathSegment?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (ext in FFMPEG_EXTENSIONS) return true
        if (ext == "wav") return false
        val song = cachedSongs?.firstOrNull { it.id.toString() == item.mediaId }
        return song != null &&
            song.path.substringAfterLast('.', "").lowercase() in FFMPEG_EXTENSIONS
    }

    /** ReplayGain: volumen base desde las etiquetas de la pista actual. */
    private fun refreshReplayGain(mediaId: String?, mode: Int) {
        val key = "$mediaId|$mode"
        if (key == replayGainKey) return
        replayGainKey = key
        replayGainJob?.cancel()
        replayGainJob = scope.launch {
            val volume = if (mediaId == null || mode == 0) {
                1f
            } else {
                withContext(Dispatchers.IO) {
                    val song = songsCached().firstOrNull { it.id.toString() == mediaId }
                        ?: return@withContext 1f
                    val tags = readEmbeddedTags(this@PlaybackService, song)
                    val gainDb = if (mode == 2) {
                        tags.replayGainAlbumDb ?: tags.replayGainTrackDb
                    } else {
                        tags.replayGainTrackDb ?: tags.replayGainAlbumDb
                    }
                    if (gainDb == null) 1f
                    else Math.pow(10.0, gainDb / 20.0).toFloat().coerceIn(0.05f, 1f)
                }
            }
            if (replayGainKey != key) return@launch
            baseVolume = volume
            publishState()
            // No pisar un solape/fundido en curso: su curva ya usa
            // baseVolume y al entregar se aplica el nuevo.
            if (crossfadeJob == null && fadeJob == null) {
                playerRef?.volume = volume
            }
        }
    }

    /**
     * Monitoreo del servicio: posición y velocidad reales del player,
     * prefs (crossfade/reanudación/ReplayGain) y siguiente MediaItem
     * de la cola del propio player. Corre con o sin Activity.
     */
    private fun startMonitor() {
        scope.launch {
            var ticks = 0
            var prefs = PrefsStore(this@PlaybackService).load()
            while (isActive) {
                val player = playerRef
                if (player != null) {
                    ticks++
                    if (ticks % 5 == 0) prefs = PrefsStore(this@PlaybackService).load()
                    refreshReplayGain(player.currentMediaItem?.mediaId, prefs.replayGainMode)
                    // Guardar reanudación cada ~5 s (antes en la UI).
                    if (prefs.resumeEnabled && player.isPlaying &&
                        ticks % 25 == 0 && player.mediaItemCount > 0
                    ) {
                        val ids = (0 until player.mediaItemCount).mapNotNull {
                            player.getMediaItemAt(it).mediaId.toLongOrNull()
                        }
                        if (ids.size == player.mediaItemCount) {
                            PrefsStore(this@PlaybackService).saveResume(
                                ids,
                                player.currentMediaItemIndex,
                                player.currentPosition.coerceAtLeast(0),
                            )
                        }
                    }
                    checkCrossfade(player, prefs)
                }
                delay(200)
            }
        }
    }

    private fun checkCrossfade(player: ExoPlayer, prefs: Prefs) {
        if (prefs.crossfadeSec <= 0 || !player.isPlaying || player.duration <= 0) return
        if (crossfadeJob != null || fadeJob != null) return
        val index = player.currentMediaItemIndex
        val key = "$index:${player.currentMediaItem?.mediaId}"
        if (crossfadeDoneKey == key) return
        // Tiempo real según velocidad (0.5x-2.0x) del propio player.
        val speed = player.playbackParameters.speed.coerceIn(0.5f, 2.0f)
        val remaining = player.duration - player.currentPosition
        val windowMs = (prefs.crossfadeSec * 1000L * speed).toLong()
        if (remaining !in 1..windowMs) return
        val nextIndex = when {
            index + 1 < player.mediaItemCount -> index + 1
            player.repeatMode == Player.REPEAT_MODE_ALL && player.mediaItemCount > 0 -> 0
            else -> -1
        }
        // Sin siguiente predecible no hay nada que fundir, salvo
        // repetir-una (fundido sobre sí misma, como antes).
        if (nextIndex < 0 && player.repeatMode != Player.REPEAT_MODE_ONE) return
        val next = if (nextIndex >= 0) player.getMediaItemAt(nextIndex) else null
        crossfadeDoneKey = key
        // Solape real solo si la siguiente es predecible: sin
        // aleatorio, sin repetir-una y sin FFmpeg exótico.
        val canOverlap = next != null && !player.shuffleModeEnabled &&
            player.repeatMode != Player.REPEAT_MODE_ONE && !isExotic(next)
        val realMs = (remaining / speed).toLong().coerceAtLeast(500)
        if (canOverlap && next != null) {
            startRealCrossfade(next, realMs, speed)
        } else {
            startFadeCrossfade(
                outMs = (remaining / speed).toLong().coerceAtLeast(200),
                inMs = prefs.crossfadeSec * 1000L,
            )
        }
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val connectionResult = super<MediaLibrarySession.Callback>.onConnect(session, controller)
            val commands = connectionResult.availableSessionCommands.buildUpon()
                .add(SessionCommand(ACTION_SLEEP_TIMER, Bundle.EMPTY))
                .add(SessionCommand(ACTION_CANCEL_CROSSFADE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .setAvailablePlayerCommands(connectionResult.availablePlayerCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_SLEEP_TIMER -> startSleepTimer(args.getInt(KEY_MINUTES, 0))
                ACTION_CANCEL_CROSSFADE -> cancelCrossfade(resetDone = true)
            }
            return Futures.immediateFuture(
                SessionResult(SessionResult.RESULT_SUCCESS, stateExtras()),
            )
        }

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
        playerRef = player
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

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Pausa real (no buffering): se cancela el solape y
                // se restaura el volumen base, venga de donde venga
                // (UI, notificación, Bluetooth, Android Auto).
                if (!isPlaying && !player.playWhenReady) cancelCrossfade()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                // Seek manual durante el solape/fundido: cancelar.
                // La entrega del propio crossfade queda exenta.
                if (reason == Player.DISCONTINUITY_REASON_SEEK &&
                    System.currentTimeMillis() > handoffUntilMs
                ) {
                    cancelCrossfade(resetDone = true)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                when (reason) {
                    Player.MEDIA_ITEM_TRANSITION_REASON_SEEK,
                    Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> {
                        // Cambio manual de pista: cancelar solape.
                        if (System.currentTimeMillis() > handoffUntilMs) {
                            cancelCrossfade(resetDone = true)
                        }
                    }
                    Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ->
                        crossfadeDoneKey = null
                    // AUTO: el fundido de entrada sigue su curso.
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // V4 P0 servicio: error visible y salto, también sin UI
                // (notificación/Bluetooth/Android Auto).
                cancelCrossfade(resetDone = true)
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
        publishState()
        startMonitor()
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
        scope.cancel()
        secondaryPlayer?.run { stop(); release() }
        secondaryPlayer = null
        deviceCallback?.let { OutputDetector.unregister(this, it) }
        AudioFx.release()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        playerRef = null
        super.onDestroy()
    }

    companion object {
        private const val ROOT_ID = "root"
        private val FFMPEG_EXTENSIONS =
            setOf("ape", "wv", "tta", "dsf", "dff", "shn", "tak", "mka")

        // Comandos de sesión personalizados (UI -> servicio).
        const val ACTION_SLEEP_TIMER = "com.autolyrics.web.SLEEP_TIMER"
        const val ACTION_CANCEL_CROSSFADE = "com.autolyrics.web.CANCEL_CROSSFADE"
        const val KEY_MINUTES = "minutes"
        // Estado publicado en session extras (servicio -> UI).
        const val KEY_SLEEP_REMAINING_MIN = "sleepRemainingMin"
        const val KEY_BASE_VOLUME = "baseVolume"
    }
}
