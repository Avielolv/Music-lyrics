package com.autolyrics.web

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.cos
import kotlin.math.sin
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import android.widget.Toast
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.withContext

private val SeedColors = listOf(
    Color(0xFF6750A4), // Morado
    Color(0xFF00696D), // Verde azulado
    Color(0xFF9C4146), // Rojo
    Color(0xFF386A20), // Verde
    Color(0xFF8F4C00), // Naranja
    Color(0xFF0061A4), // Azul
    Color(0xFF984061), // Rosa
)
private val SeedNames = listOf("Morado", "Verde azulado", "Rojo", "Verde", "Naranja", "Azul", "Rosa")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AutoLyricsApp() }
    }
}

@Composable
private fun AutoLyricsTheme(prefs: Prefs, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (prefs.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val seed = if (prefs.customColorEnabled) Color(prefs.customColorArgb) else SeedColors[prefs.seedIndex.coerceIn(0, SeedColors.lastIndex)]
    // Etapa 3: identidades con paleta propia (C Glass/Neón por defecto).
    val identityScheme = when (prefs.identity) {
        0 -> if (dark) darkColorScheme(
            primary = Color(0xFFE8DCC8), secondary = Color(0xFFC9A86A),
            tertiary = Color(0xFF9C6644), background = Color(0xFF171310),
            surface = Color(0xFF221C17), surfaceVariant = Color(0xFF2E2620),
            onBackground = Color(0xFFF3EAD9), onSurface = Color(0xFFF3EAD9),
            outline = Color(0xFF6B5B49),
        ) else lightColorScheme(
            primary = Color(0xFF7A4A21), secondary = Color(0xFF9C6644),
            tertiary = Color(0xFF606C38), background = Color(0xFFF7F0E3),
            surface = Color(0xFFFFFBF2), surfaceVariant = Color(0xFFEEE2CC),
            onBackground = Color(0xFF241A10), onSurface = Color(0xFF241A10),
            outline = Color(0xFFB09A7A),
        )
        1 -> darkColorScheme(
            primary = Color(0xFFFFB300), secondary = Color(0xFF8D9EAE),
            tertiary = Color(0xFFFF5722), background = Color(0xFF0D0F12),
            surface = Color(0xFF161A1F), surfaceVariant = Color(0xFF21272F),
            onBackground = Color(0xFFE8EDF2), onSurface = Color(0xFFE8EDF2),
            outline = Color(0xFF45525F),
        )
        else -> darkColorScheme(
            primary = Color(0xFFB388FF), secondary = Color(0xFF7C4DFF),
            tertiary = Color(0xFF00E5FF), background = Color(0xFF120826),
            surface = Color(0xFF1E1238), surfaceVariant = Color(0xFF28194A),
            onBackground = Color(0xFFF5F0FF), onSurface = Color(0xFFF5F0FF),
            onSurfaceVariant = Color(0xFFC9B8E8), outline = Color(0xFF4A3670),
        )
    }
    val baseScheme = when {
        prefs.useCustomTheme -> identityScheme.copy(
            primary = Color(prefs.themePrimary),
            secondary = Color(prefs.themeSecondary),
            tertiary = Color(prefs.themeAccent),
            background = Color(prefs.themeBackground),
            surface = Color(prefs.themeSurface),
            surfaceVariant = Color(prefs.themeCard),
            onBackground = Color(prefs.themeText),
            onSurface = Color(prefs.themeText),
            onSurfaceVariant = Color(prefs.themeIcon),
            outline = Color(prefs.themeBorder),
            outlineVariant = Color(prefs.themeBorder),
        )
        prefs.customColorEnabled -> identityScheme.copy(primary = seed)
        prefs.dynamicColor && prefs.identity == 0 &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> identityScheme
    }
    val colorScheme = if (prefs.themeMode == ThemeMode.AMOLED) {
        baseScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceVariant = Color(0xFF141414),
        )
    } else baseScheme
    val schemeWithAlpha = colorScheme.copy(
        surfaceVariant = colorScheme.surfaceVariant.copy(alpha = prefs.surfaceAlpha.coerceIn(0.4f, 1f)),
        surface = if (prefs.themeMode == ThemeMode.AMOLED) colorScheme.surface
            else colorScheme.surface.copy(alpha = prefs.surfaceAlpha.coerceIn(0.4f, 1f)),
    )
    val importedFamily = remember(prefs.importedFontPath) {
        if (prefs.importedFontPath.isBlank()) null else runCatching {
            val f = java.io.File(prefs.importedFontPath)
            if (f.exists()) androidx.compose.ui.text.font.FontFamily(
                androidx.compose.ui.text.font.Font(f),
            ) else null
        }.getOrNull()
    }
    val fontFamily = importedFamily ?: when (prefs.fontStyle) {
        1 -> androidx.compose.ui.text.font.FontFamily.Serif
        2 -> androidx.compose.ui.text.font.FontFamily.Monospace
        3 -> androidx.compose.ui.text.font.FontFamily.Cursive
        else -> androidx.compose.ui.text.font.FontFamily.Default
    }
    val baseTypography = androidx.compose.material3.Typography()
    fun styled(t: androidx.compose.ui.text.TextStyle) = t.copy(
        fontFamily = fontFamily,
        fontSize = t.fontSize * prefs.fontScaleGlobal.coerceIn(0.8f, 1.4f),
        fontWeight = androidx.compose.ui.text.font.FontWeight(
            prefs.fontWeightGlobal.coerceIn(300, 800),
        ),
        letterSpacing = prefs.letterSpacingEm.coerceIn(-0.02f, 0.12f).sp,
    )
    val typography = baseTypography.copy(
        displayLarge = styled(baseTypography.displayLarge),
        headlineSmall = styled(baseTypography.headlineSmall),
        titleLarge = styled(baseTypography.titleLarge),
        titleSmall = styled(baseTypography.titleSmall),
        bodyLarge = styled(baseTypography.bodyLarge),
        bodyMedium = styled(baseTypography.bodyMedium),
        bodySmall = styled(baseTypography.bodySmall),
        labelMedium = styled(baseTypography.labelMedium),
    )
    val corner = when (prefs.cornerStyle) { 0 -> 0.dp; 2 -> 28.dp; else -> 12.dp }
    val buttonCorner = when (prefs.buttonShape) { 1 -> 50.dp; 2 -> 4.dp; else -> 20.dp }
    val shapes = androidx.compose.material3.Shapes(
        extraSmall = RoundedCornerShape(buttonCorner),
        small = RoundedCornerShape(buttonCorner),
        medium = RoundedCornerShape(corner),
        large = RoundedCornerShape(corner),
        extraLarge = RoundedCornerShape(corner),
    )
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDesignTokens provides designTokensFrom(prefs),
    ) {
        MaterialTheme(colorScheme = schemeWithAlpha, typography = typography, shapes = shapes, content = content)
    }
}

private enum class Tab(val label: String) {
    SONGS("Canciones"), FOLDERS("Carpetas"), ALBUMS("Álbumes"), ARTISTS("Artistas")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoLyricsApp() {
    val context = LocalContext.current
    val prefsStore = remember { PrefsStore(context) }
    var prefs by remember { mutableStateOf(prefsStore.load()) }
    // Fase 5: si cambia la salida de audio, la UI refleja el perfil nuevo.
    androidx.compose.runtime.DisposableEffect(Unit) {
        val callback = OutputDetector.register(context) { prefs = it }
        onDispose { OutputDetector.unregister(context, callback) }
    }
    // V4 rendimiento: estado inmediato, persistencia con debounce
    // (antes cada tick de slider serializaba las ~120 claves).
    var saveJob by remember { mutableStateOf<Job?>(null) }
    val saveScope = rememberCoroutineScope()
    fun updatePrefs(new: Prefs) {
        prefs = new
        saveJob?.cancel()
        saveJob = saveScope.launch {
            delay(250)
            prefsStore.save(new)
        }
    }
    DisposableEffect(Unit) {
        onDispose { saveJob?.cancel(); prefsStore.save(prefs) }
    }

    AutoLyricsTheme(prefs) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            AppContent(prefs, ::updatePrefs)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppContent(prefs: Prefs, updatePrefs: (Prefs) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        hasPermission = result[audioPermission] == true ||
            ContextCompat.checkSelfPermission(context, audioPermission) ==
            PackageManager.PERMISSION_GRANTED
    }

    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            loading = true
            songs = withContext(Dispatchers.IO) { loadSongs(context) }
            loading = false
        }
    }

    // ── Controlador de reproducción (Media3) ──
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var controllerFuture by remember { mutableStateOf<ListenableFuture<MediaController>?>(null) }
    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            { runCatching { controller = future.get() } },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            controllerFuture?.let { MediaController.releaseFuture(it) }
        }
    }

    var currentSong by remember { mutableStateOf<Song?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var shuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var showPlayer by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf<List<Song>>(emptyList()) }

    // ── Fase 6: volumen (ReplayGain + fundidos), sleep timer, reanudación ──
    val prefsStore = remember { PrefsStore(context) }
    var baseVolume by remember { mutableStateOf(1f) }
    var sleepRemainingMin by remember { mutableIntStateOf(0) }
    var sleepJob by remember { mutableStateOf<Job?>(null) }
    var fadeJob by remember { mutableStateOf<Job?>(null) }
    var crossfadeDoneFor by remember { mutableStateOf<Long?>(null) }
    // Fase 8: segundo reproductor para crossfade con solape real.
    var crossfadePlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var crossfadeJob by remember { mutableStateOf<Job?>(null) }
    var ffmpegJob by remember { mutableStateOf<Job?>(null) }

    fun cancelRealCrossfade(restoreVolume: Boolean = true) {
        crossfadeJob?.cancel(); crossfadeJob = null
        crossfadePlayer?.run { stop(); release() }; crossfadePlayer = null
        if (restoreVolume) controller?.volume = baseVolume
    }

    fun startRealCrossfade(next: Song, durationMs: Long) {
        val c = controller ?: return
        cancelRealCrossfade(restoreVolume = false)
        // Sin DSP propio en el secundario: el motor nativo es único
        // y compartir su estado entre dos pistas lo contaminaría.
        // La siguiente entra limpia durante el solape y al entregar
        // el principal ya suena con DSP/efectos como siempre.
        val second = ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                false, // sin pedir foco: el principal lo conserva
            )
            .build()
        crossfadePlayer = second
        second.volume = 0f
        second.setMediaItem(MediaItem.fromUri(next.uri))
        second.setPlaybackSpeed(prefs.playbackSpeed)
        second.prepare()
        second.play()
        val startedAt = System.currentTimeMillis()
        crossfadeJob = scope.launch {
            // Curva de potencia constante: coseno sale, seno entra.
            while (true) {
                val elapsed = System.currentTimeMillis() - startedAt
                val t = (elapsed.toFloat() / durationMs).coerceIn(0f, 1f)
                c.volume = (baseVolume * cos(t * Math.PI / 2)).toFloat().coerceIn(0f, 1f)
                second.volume = (baseVolume * sin(t * Math.PI / 2)).toFloat().coerceIn(0f, 1f)
                if (t >= 1f) break
                delay(30)
            }
            // Entrega: el principal salta a la siguiente ya avanzada
            // lo que duró el solape y el secundario se apaga.
            val advancedMs = (durationMs * prefs.playbackSpeed).toLong()
            c.seekToNextMediaItem()
            c.seekTo(advancedMs)
            c.volume = baseVolume
            second.stop(); second.release()
            if (crossfadePlayer === second) crossfadePlayer = null
            crossfadeJob = null
        }
    }
    var resumeRestored by remember { mutableStateOf(false) }

    fun applyVolume(factor: Float) {
        controller?.volume = (baseVolume * factor).coerceIn(0f, 1f)
    }

    fun fadeTo(target: Float, durationMs: Int, onDone: () -> Unit = {}) {
        fadeJob?.cancel()
        val c = controller ?: run { onDone(); return }
        if (durationMs <= 0) {
            c.volume = (baseVolume * target).coerceIn(0f, 1f)
            onDone()
            return
        }
        val start = if (baseVolume > 0f) c.volume / baseVolume else 1f
        fadeJob = scope.launch {
            val steps = maxOf(1, durationMs / 30)
            for (i in 1..steps) {
                val f = start + (target - start) * i / steps
                c.volume = (baseVolume * f).coerceIn(0f, 1f)
                delay(30)
            }
            onDone()
        }
    }

    fun playPauseWithFade() {
        val c = controller ?: return
        if (c.isPlaying) {
            cancelRealCrossfade()
            fadeTo(0f, prefs.fadeMs) {
                c.pause()
                applyVolume(1f)
            }
        } else {
            c.volume = 0f
            c.play()
            fadeTo(1f, prefs.fadeMs)
        }
    }

    fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        sleepRemainingMin = minutes
        if (minutes <= 0) return
        sleepJob = scope.launch {
            var remainingSec = minutes * 60
            while (remainingSec > 0) {
                delay(1000)
                remainingSec--
                sleepRemainingMin = (remainingSec + 59) / 60
            }
            // Apagado con fundido de 10 s
            fadeTo(0f, 10_000) {
                controller?.pause()
                applyVolume(1f)
            }
            sleepRemainingMin = 0
        }
    }

    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val id = mediaItem?.mediaId?.toLongOrNull()
                currentSong = queue.firstOrNull { it.id == id } ?: currentSong
                durationMs = c.duration.coerceAtLeast(0)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
                ) crossfadeDoneFor = null
            }

            override fun onPlayerError(error: PlaybackException) {
                // V4 P0: ningún fallo silencioso; avisar y saltar.
                Toast.makeText(
                    context,
                    "No se pudo reproducir: ${error.errorCodeName}. Saltando a la siguiente.",
                    Toast.LENGTH_LONG,
                ).show()
                cancelRealCrossfade()
                if (c.hasNextMediaItem()) {
                    c.seekToNextMediaItem(); c.prepare(); c.play()
                } else {
                    c.pause()
                }
            }

            override fun onShuffleModeEnabledChanged(enabled: Boolean) {
                shuffle = enabled
            }

            override fun onRepeatModeChanged(mode: Int) {
                repeatMode = mode
            }
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }

    LaunchedEffect(controller, isPlaying, currentSong, prefs.crossfadeSec, prefs.resumeEnabled, queue) {
        var ticks = 0
        while (true) {
            controller?.let { c ->
                positionMs = c.currentPosition.coerceAtLeast(0)
                if (c.duration > 0) durationMs = c.duration
                // Crossfade (Fase 8): solape real con segundo
                // reproductor cuando la siguiente es predecible (sin
                // aleatorio ni repetir-una y no requiere FFmpeg);
                // si no, fundido de volumen de la Fase 6.
                val song = currentSong
                if (prefs.crossfadeSec > 0 && c.isPlaying && song != null &&
                    c.duration > 0 && c.hasNextMediaItem() &&
                    crossfadeDoneFor != song.id
                ) {
                    // V4 P0: tiempo real según velocidad (0.5x-2.0x).
                    val speed = prefs.playbackSpeed.coerceIn(0.5f, 2.0f)
                    val remaining = c.duration - c.currentPosition
                    val windowMs = (prefs.crossfadeSec * 1000L * speed).toLong()
                    if (remaining in 1..windowMs) {
                        crossfadeDoneFor = song.id
                        val idx = c.currentMediaItemIndex
                        val nextIdx = when {
                            idx + 1 < queue.size -> idx + 1
                            repeatMode == Player.REPEAT_MODE_ALL && queue.isNotEmpty() -> 0
                            else -> -1
                        }
                        val next = queue.getOrNull(nextIdx)
                        val ffmpegExt = listOf(".ape", ".wv", ".tta", ".dsf", ".dff", ".shn", ".tak", ".mka")
                        val canOverlap = next != null && !shuffle &&
                            repeatMode != Player.REPEAT_MODE_ONE &&
                            queue.getOrNull(idx)?.id == song.id &&
                            ffmpegExt.none { next.path.lowercase().endsWith(it) }
                        if (canOverlap && next != null) {
                            startRealCrossfade(next, (remaining / speed).toLong().coerceAtLeast(500))
                        } else {
                            fadeTo(0f, (remaining / speed).toInt().coerceAtLeast(200)) {
                                fadeTo(1f, prefs.crossfadeSec * 1000)
                            }
                        }
                    }
                }
                // Guardar reanudación cada ~5 s
                ticks++
                if (prefs.resumeEnabled && c.isPlaying && ticks % 20 == 0 && queue.isNotEmpty()) {
                    prefsStore.saveResume(
                        queue.map { it.id },
                        c.currentMediaItemIndex,
                        c.currentPosition.coerceAtLeast(0),
                    )
                }
            }
            delay(if (controller?.isPlaying == true || showPlayer) 250 else 1000)
        }
    }

    // Velocidad de reproducción persistente
    LaunchedEffect(controller, prefs.playbackSpeed) {
        controller?.setPlaybackSpeed(prefs.playbackSpeed)
    }

    // ReplayGain: ganancia de las etiquetas incrustadas
    LaunchedEffect(currentSong?.id, prefs.replayGainMode) {
        val song = currentSong
        baseVolume = if (song == null || prefs.replayGainMode == 0) {
            1f
        } else {
            val tags = withContext(Dispatchers.IO) { readEmbeddedTags(context, song) }
            val gainDb = if (prefs.replayGainMode == 2) {
                tags.replayGainAlbumDb ?: tags.replayGainTrackDb
            } else {
                tags.replayGainTrackDb ?: tags.replayGainAlbumDb
            }
            if (gainDb == null) 1f
            else Math.pow(10.0, gainDb / 20.0).toFloat().coerceIn(0.05f, 1f)
        }
        applyVolume(1f)
    }

    // Reanudación: restaurar cola y posición (en pausa) al abrir
    LaunchedEffect(controller, songs, prefs.resumeEnabled) {
        val c = controller ?: return@LaunchedEffect
        if (!prefs.resumeEnabled || resumeRestored || songs.isEmpty()) {
            return@LaunchedEffect
        }
        if (c.mediaItemCount > 0) {
            resumeRestored = true
            return@LaunchedEffect
        }
        val (ids, index, pos) = prefsStore.loadResume() ?: run {
            resumeRestored = true
            return@LaunchedEffect
        }
        val byId = songs.associateBy { it.id }
        val restored = ids.mapNotNull { byId[it] }
        if (restored.isEmpty()) {
            resumeRestored = true
            return@LaunchedEffect
        }
        queue = restored
        val startIndex = index.coerceIn(0, restored.lastIndex)
        val items = restored.map { song ->
            MediaItem.Builder()
                .setMediaId(song.id.toString())
                .setUri(song.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(song.title)
                        .setArtist(song.artist)
                        .setAlbumTitle(song.album)
                        .build(),
                )
                .build()
        }
        c.setMediaItems(items, startIndex, pos)
        c.prepare()
        c.setPlaybackSpeed(prefs.playbackSpeed)
        currentSong = restored[startIndex]
        positionMs = pos
        resumeRestored = true
    }

    fun mediaItemFor(song: Song, uri: android.net.Uri): MediaItem =
        MediaItem.Builder()
            .setMediaId(song.id.toString())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setAlbumTitle(song.album)
                    .build(),
            )
            .build()

    fun playQueue(list: List<Song>, startIndex: Int) {
        val c = controller ?: return
        queue = list
        crossfadeDoneFor = null
        cancelRealCrossfade()
        ffmpegJob?.cancel()
        val start = list.getOrNull(startIndex)
        currentSong = start
        showPlayer = true
        // V4 P0 FFmpeg/cola: se decodifican TODAS las pistas exóticas de
        // la cola (antes solo la inicial y las demás fallaban al llegar),
        // en orden desde la inicial, cancelable si cambia la selección y
        // con error visible por pista (sin fallos silenciosos).
        ffmpegJob = scope.launch {
            val uris = HashMap<Long, android.net.Uri>()
            val ordered = list.drop(startIndex) + list.take(startIndex)
            var started = false
            for (song in ordered) {
                coroutineContext.ensureActive()
                if (FfmpegNative.needsFfmpeg(song.path)) {
                    FfmpegFallback.decode(context, song)
                        .onSuccess { uris[song.id] = it }
                        .onFailure { e ->
                            Toast.makeText(
                                context,
                                "FFmpeg no pudo decodificar ${song.title}: ${e.message}",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                }
                // En cuanto la inicial está lista, arranca sin esperar
                // al resto de la cola.
                if (song.id == start?.id && !started) {
                    started = true
                    val items = list.map { mediaItemFor(it, uris[it.id] ?: it.uri) }
                    c.setMediaItems(items, startIndex, 0)
                    c.prepare()
                    c.setPlaybackSpeed(prefs.playbackSpeed)
                    c.volume = 0f
                    c.play()
                    fadeTo(1f, prefs.fadeMs)
                }
            }
            // Cola completa ya decodificada: sustituir URIs exóticas
            // conservando índice y posición si algo cambió.
            if (uris.keys.any { id -> list.firstOrNull { it.id == id }?.id != start?.id } && queue == list) {
                val idx = c.currentMediaItemIndex
                val pos = c.currentPosition.coerceAtLeast(0)
                val playing = c.isPlaying
                val items = list.map { mediaItemFor(it, uris[it.id] ?: it.uri) }
                c.setMediaItems(items, idx.coerceIn(0, list.lastIndex), pos)
                c.prepare()
                c.setPlaybackSpeed(prefs.playbackSpeed)
                if (playing) c.play()
            }
        }
    }

    var tab by remember { mutableStateOf(Tab.SONGS) }
    var query by remember { mutableStateOf("") }
    var groupFilter by remember { mutableStateOf<Pair<Tab, String>?>(null) }

    val visibleSongs = remember(songs, prefs.onlySelectedFolders, prefs.excludedFolders, prefs.includedFolders) {
        songs.filter { prefs.isFolderUsed(it.folder) }
    }
    val filtered = remember(visibleSongs, query, groupFilter) {
        var list = visibleSongs
        groupFilter?.let { (kind, name) ->
            list = list.filter { song ->
                when (kind) {
                    Tab.FOLDERS -> song.folder == name
                    Tab.ALBUMS -> song.album == name
                    Tab.ARTISTS -> song.artist == name
                    Tab.SONGS -> true
                }
            }
        }
        if (query.isNotBlank()) {
            val q = query.trim().lowercase()
            list = list.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
        }
        list
    }

    if (showPlayer && currentSong != null) {
        PlayerScreen(
            song = currentSong!!,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = if (durationMs > 0) durationMs else currentSong!!.durationMs,
            shuffle = shuffle,
            repeatMode = repeatMode,
            prefs = prefs,
            onPrefsChange = updatePrefs,
            onBack = { showPlayer = false },
            onPlayPause = { playPauseWithFade() },
            onNext = { crossfadeDoneFor = null; cancelRealCrossfade(); controller?.seekToNextMediaItem() },
            onPrevious = { crossfadeDoneFor = null; cancelRealCrossfade(); controller?.seekToPreviousMediaItem() },
            sleepRemainingMin = sleepRemainingMin,
            onSleepTimer = { startSleepTimer(it) },
            onSeek = { cancelRealCrossfade(); crossfadeDoneFor = null; controller?.seekTo(it) },
            onToggleShuffle = { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } },
            onCycleRepeat = {
                controller?.let {
                    it.repeatMode = when (it.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }
            },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(groupFilter?.second ?: "AutoLyrics") },
                navigationIcon = {
                    if (groupFilter != null) {
                        IconButton(onClick = { groupFilter = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Personalización")
                    }
                },
            )
        },
        bottomBar = {
            Column {
                if (currentSong != null) {
                    MiniPlayer(
                        song = currentSong!!,
                        isPlaying = isPlaying,
                        onClick = { showPlayer = true },
                        onPlayPause = { playPauseWithFade() },
                        onNext = { controller?.seekToNextMediaItem() },
                    )
                }
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == Tab.SONGS && groupFilter == null,
                        onClick = { tab = Tab.SONGS; groupFilter = null },
                        icon = { Icon(Icons.Filled.LibraryMusic, contentDescription = null) },
                        label = { Text(Tab.SONGS.label) },
                    )
                    if (prefs.showTabFolders) NavigationBarItem(
                        selected = tab == Tab.FOLDERS,
                        onClick = { tab = Tab.FOLDERS; groupFilter = null },
                        icon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                        label = { Text(Tab.FOLDERS.label) },
                    )
                    if (prefs.showTabAlbums) NavigationBarItem(
                        selected = tab == Tab.ALBUMS,
                        onClick = { tab = Tab.ALBUMS; groupFilter = null },
                        icon = { Icon(Icons.Filled.Album, contentDescription = null) },
                        label = { Text(Tab.ALBUMS.label) },
                    )
                    if (prefs.showTabArtists) NavigationBarItem(
                        selected = tab == Tab.ARTISTS,
                        onClick = { tab = Tab.ARTISTS; groupFilter = null },
                        icon = { Icon(Icons.Filled.Person, contentDescription = null) },
                        label = { Text(Tab.ARTISTS.label) },
                    )
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()
            .background(
                when (prefs.bgLibraryStyle) {
                    1 -> androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background))
                    2 -> androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color(prefs.gradientStart), Color(prefs.gradientEnd)))
                    3 -> androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color.Black, Color.Black))
                    else -> androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.background))
                },
            )) {
            if (!hasPermission) {
                PermissionRequest(onRequest = {
                    val perms = mutableListOf(audioPermission)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        perms += Manifest.permission.POST_NOTIFICATIONS
                    }
                    permissionLauncher.launch(perms.toTypedArray())
                })
            } else if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("Buscar canciones, artistas, álbumes…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                )
                when {
                    groupFilter != null || tab == Tab.SONGS -> {
                        if (filtered.isEmpty()) {
                            EmptyMessage("No se encontraron canciones en el almacenamiento interno.")
                        } else {
                            SongList(
                                songs = when (prefs.librarySort) {
                                    1 -> filtered.sortedBy { it.artist.lowercase() }
                                    2 -> filtered.sortedBy { it.album.lowercase() }
                                    3 -> filtered.sortedByDescending { it.durationMs }
                                    else -> filtered.sortedBy { it.title.lowercase() }
                                },
                                currentSong = currentSong,
                                prefs = prefs,
                                onClick = { index -> playQueue(
                                    when (prefs.librarySort) {
                                        1 -> filtered.sortedBy { it.artist.lowercase() }
                                        2 -> filtered.sortedBy { it.album.lowercase() }
                                        3 -> filtered.sortedByDescending { it.durationMs }
                                        else -> filtered.sortedBy { it.title.lowercase() }
                                    }, index) },
                            )
                        }
                    }
                    tab == Tab.FOLDERS -> GroupList(
                        groups = visibleSongs.groupBy { it.folder }.toSortedMap(),
                        icon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                        shortNames = prefs.shortFolders,
                        onClick = { name -> groupFilter = Tab.FOLDERS to name },
                    )
                    tab == Tab.ALBUMS -> GroupList(
                        groups = visibleSongs.groupBy { it.album }.toSortedMap(),
                        icon = { Icon(Icons.Filled.Album, contentDescription = null) },
                        shortNames = false,
                        onClick = { name -> groupFilter = Tab.ALBUMS to name },
                    )
                    tab == Tab.ARTISTS -> GroupList(
                        groups = visibleSongs.groupBy { it.artist }.toSortedMap(),
                        icon = { Icon(Icons.Filled.Person, contentDescription = null) },
                        shortNames = false,
                        onClick = { name -> groupFilter = Tab.ARTISTS to name },
                    )
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            prefs = prefs,
            allSongs = songs,
            onDismiss = { showSettings = false },
            onChange = updatePrefs,
        )
    }
}

@Composable
private fun PermissionRequest(onRequest: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.LibraryMusic,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "AutoLyrics necesita permiso para leer tu música",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Con el permiso de audio se buscan las canciones guardadas en el " +
                "almacenamiento interno de tu teléfono. Nada sale de tu dispositivo, " +
                "salvo la consulta de letras a LRCLIB.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text("Permitir acceso a mi música") }
    }
}

@Composable
private fun EmptyMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun Artwork(song: Song, modifier: Modifier = Modifier, round: Boolean = false) {
    val context = LocalContext.current
    var bitmap by remember(song.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(song.id) {
        bitmap = withContext(Dispatchers.IO) { loadArtwork(context, song, 256) }
    }
    val shape = if (round) CircleShape else RoundedCornerShape(14.dp)
    Box(
        modifier = modifier.clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                Icons.Filled.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SongList(songs: List<Song>, currentSong: Song?, prefs: Prefs, onClick: (Int) -> Unit) {
    val coverDp = when (prefs.libraryCoverSize) { 0 -> 40.dp; 2 -> 72.dp; else -> 52.dp }
    if (prefs.libraryGrid) {
        val gap = when (prefs.libraryDensity) { 0 -> 6.dp; 2 -> 18.dp; else -> 12.dp }
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = if (prefs.libraryColumns in 2..4) {
                androidx.compose.foundation.lazy.grid.GridCells.Fixed(prefs.libraryColumns)
            } else {
                androidx.compose.foundation.lazy.grid.GridCells.Adaptive(
                    minSize = when (prefs.libraryCoverSize) { 0 -> 96.dp; 2 -> 160.dp; else -> 128.dp },
                )
            },
            modifier = Modifier.fillMaxSize().padding(gap),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            items(songs.size, key = { songs[it].id }) { index ->
                val song = songs[index]
                Column(modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            when (prefs.libraryCardStyle) {
                                1 -> Color.Transparent
                                else -> MaterialTheme.colorScheme.surfaceVariant
                                    .copy(alpha = 0.55f)
                            },
                        )
                        .then(
                            if (prefs.libraryCardStyle == 2) Modifier.border(
                                1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                RoundedCornerShape(16.dp),
                            ) else Modifier,
                        )
                        .clickable { onClick(index) }
                        .padding(if (prefs.libraryCardStyle == 1) 0.dp else 8.dp)) {
                    Artwork(song, Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (song.id == currentSong?.id) FontWeight.Bold else null,
                        color = if (song.id == currentSong?.id) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp))
                    Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(songs.withIndex().toList(), key = { it.value.id }) { (index, song) ->
            ListItem(
                headlineContent = {
                    Text(
                        song.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (song.id == currentSong?.id) FontWeight.Bold else null,
                        color = if (song.id == currentSong?.id) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                },
                supportingContent = {
                    Text(
                        "${song.artist} · ${song.album}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingContent = { Artwork(song, Modifier.size(coverDp)) },
                trailingContent = { Text(formatDuration(song.durationMs)) },
                modifier = Modifier.clickable { onClick(index) },
            )
        }
    }
}

@Composable
private fun GroupList(
    groups: Map<String, List<Song>>,
    icon: @Composable () -> Unit,
    shortNames: Boolean,
    onClick: (String) -> Unit,
) {
    if (groups.isEmpty()) {
        EmptyMessage("No se encontraron canciones en el almacenamiento interno.")
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(groups.entries.toList(), key = { it.key }) { (name, list) ->
            val displayName = if (shortNames) name.substringAfterLast('/') else name
            ListItem(
                headlineContent = {
                    Text(displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = {
                    Text(
                        if (shortNames && displayName != name) {
                            "$name · ${list.size} canciones"
                        } else {
                            "${list.size} canciones"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingContent = { icon() },
                modifier = Modifier.clickable { onClick(name) },
            )
        }
    }
}

@Composable
private fun MiniPlayer(
    song: Song,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(song, Modifier.size(48.dp))
            Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold)
                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onPlayPause) {
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Siguiente")
            }
        }
    }
}
