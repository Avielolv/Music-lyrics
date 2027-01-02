@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.autolyrics.web

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.width
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    song: Song,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    shuffle: Boolean,
    repeatMode: Int,
    prefs: Prefs,
    onPrefsChange: (Prefs) -> Unit,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    sleepRemainingMin: Int = 0,
    onSleepTimer: (Int) -> Unit = {},
) {
    val designSpec = remember(prefs) { specForId(prefs.playerDesignId, prefs) }
    // V4 Bloque 1: tokens con herencia Global->Reproductor->Componente.
    val tokens = LocalDesignTokens.current
    val controlTokens = remember(prefs) {
        designTokensFrom(prefs, TokenScreen.REPRODUCTOR, TokenComponent.CONTROLES)
    }
    val barTokens = remember(prefs) {
        designTokensFrom(prefs, TokenScreen.REPRODUCTOR, TokenComponent.BARRAS)
    }
    var showLyrics by remember { mutableStateOf(false) }
    // V4 Bloque 2: editor por bloques con + sobre el reproductor real.
    var editMode by remember { mutableStateOf(false) }
    var addAtIndex by remember { mutableStateOf<Int?>(null) }
    var colorTarget by remember { mutableStateOf<String?>(null) }
    val blocks = prefs.playerBlocks()
    val titleArgb = remember(prefs) {
        designTokensFrom(prefs, TokenScreen.REPRODUCTOR, TokenComponent.TITULO)
            .semantic.text.toArgb()
    }
    val artistArgb = remember(prefs) {
        if (prefs.componentOverrideArgb(TokenComponent.ARTISTA, "text") != null) {
            designTokensFrom(prefs, TokenScreen.REPRODUCTOR, TokenComponent.ARTISTA)
                .semantic.text.toArgb()
        } else {
            designTokensFrom(prefs, TokenScreen.REPRODUCTOR).mutedText.toArgb()
        }
    }
    var showEq by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var showFidelity by remember { mutableStateOf(false) }
    var lyrics by remember(song.id) { mutableStateOf<LyricsResult?>(null) }
    var loadingLyrics by remember(song.id) { mutableStateOf(false) }
    var showManualLyrics by remember { mutableStateOf(false) }
    val lyricsContext = androidx.compose.ui.platform.LocalContext.current
    // Etapa 2: pantalla casi completa en letras (controles ocultos) y
    // offset fino guardado por canción; si no tiene, manda el global.
    var controlsVisible by remember { mutableStateOf(true) }
    val prefsStore = remember(lyricsContext) { PrefsStore(lyricsContext) }
    var songOffsetMs by remember(song.id) {
        mutableStateOf(prefsStore.lyricsOffsetFor(song.id) ?: prefs.lyricsOffsetMs)
    }
    LaunchedEffect(showLyrics, controlsVisible, prefs.lyricsMode,
        prefs.lyricsAutoHideControls, prefs.lyricsTapControls) {
        if (showLyrics && controlsVisible && prefs.lyricsTapControls &&
            (prefs.lyricsMode == 5 ||
                (prefs.lyricsAutoHideControls && prefs.lyricsMode in listOf(1, 4, 5, 6)))
        ) {
            delay(3500)
            controlsVisible = false
        }
    }

    val lyricsWanted = showLyrics || PlayerBlock.LYRICS in blocks
    LaunchedEffect(song.id, lyricsWanted) {
        if (lyricsWanted && lyrics == null && !loadingLyrics) {
            loadingLyrics = true
            lyrics = fetchLyrics(lyricsContext, song)
            loadingLyrics = false
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            if (controlsVisible || !showLyrics || editMode) TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = tokens.semantic.surface.copy(alpha = tokens.surfaceAlpha),
                    titleContentColor = tokens.semantic.text,
                    navigationIconContentColor = tokens.semantic.icon,
                ),
                title = {
                    Text(
                        if (editMode) "Editar reproductor" else "Reproduciendo",
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    if (editMode) {
                        IconButton(onClick = {
                            onPrefsChange(
                                prefs.withPlayerBlocks(DEFAULT_PLAYER_BLOCKS)
                                    .withComponentOverride(TokenComponent.TITULO, "text", null)
                                    .withComponentOverride(TokenComponent.ARTISTA, "text", null),
                            )
                        }) {
                            Icon(Icons.Filled.RestartAlt,
                                contentDescription = "Restablecer diseño por defecto")
                        }
                        IconButton(onClick = { editMode = false }) {
                            Icon(Icons.Filled.Check, contentDescription = "Listo")
                        }
                    } else {
                        IconButton(onClick = {
                            editMode = true
                            showLyrics = false
                            controlsVisible = true
                        }) {
                            Icon(Icons.Filled.Edit,
                                contentDescription = "Editar diseño por bloques")
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize()
                .then(
                    when (prefs.backgroundStyle) {
                        1 -> Modifier.background(tokens.semantic.background)
                        2 -> Modifier.background(Color.Black)
                        else -> Modifier.background(
                            Brush.verticalGradient(
                                listOf(
                                    tokens.semantic.gradientStart,
                                    tokens.semantic.gradientEnd,
                                    tokens.semantic.background,
                                ),
                            ),
                        )
                    },
                )
                .then(
                    if (!showLyrics && (prefs.swipeGestures || prefs.doubleTapGesture)) {
                        Modifier.pointerInput(showLyrics, prefs.swipeGestures, prefs.doubleTapGesture) {
                            if (prefs.doubleTapGesture) {
                                detectTapGestures(onDoubleTap = { onPlayPause() })
                            }
                        }.pointerInput(prefs.swipeGestures) {
                            if (prefs.swipeGestures) {
                                var total = 0f
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        if (total < -120f) onNext() else if (total > 120f) onPrevious()
                                        total = 0f
                                    },
                                ) { _, drag -> total += drag }
                            }
                        }
                    } else Modifier,
                ),
        ) {
            if (prefs.backgroundStyle == 4 && prefs.customBackgroundPath.isNotBlank()) {
                val bgBitmap = remember(prefs.customBackgroundPath) {
                    runCatching {
                        android.graphics.BitmapFactory.decodeFile(prefs.customBackgroundPath)
                    }.getOrNull()
                }
                if (bgBitmap != null) {
                    Image(bgBitmap.asImageBitmap(), contentDescription = null,
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(tokens.semantic.background.copy(alpha = prefs.bgDarken.coerceIn(0f, 0.9f))))
                }
            }
            if (prefs.backgroundStyle == 3) {
                // Portada difuminada de fondo (blur real de Compose)
                Artwork(
                    song,
                    Modifier.fillMaxSize().blur(prefs.bgBlurDp.coerceIn(0, 80).dp),
                )
                Box(Modifier.fillMaxSize().background(tokens.semantic.background.copy(alpha = prefs.bgDarken.coerceIn(0f, 0.9f))))
            }
        // V4 Bloque 2: el reproductor real renderiza la composición
        // guardada (Prefs.playerBlocksJson) en orden; en modo edición
        // cada bloque lleva cabecera subir/bajar/quitar y botones «+»
        // entre bloques para insertar los que faltan.
        val blockContent: @Composable ColumnScope.(PlayerBlock) -> Unit = { block ->
            when (block) {
                PlayerBlock.COVER -> {
                    Box(
                        modifier = Modifier.fillMaxWidth()
                            .then(if (editMode) Modifier else Modifier.weight(1f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Crossfade(
                            targetState = showLyrics && PlayerBlock.LYRICS !in blocks,
                            label = "portada-letras",
                        ) { lyricsMode ->
                            if (lyricsMode) {
                                Column(
                                    Modifier.fillMaxWidth()
                                        .then(if (editMode) Modifier.height(320.dp) else Modifier.fillMaxSize()),
                                ) {
                                    Box(Modifier.weight(1f)) {
                                        ProvideScreenTokens(prefs, TokenScreen.LETRAS) {
                                            LyricsStage2View(
                                                song = song,
                                                lyrics = lyrics,
                                                loading = loadingLyrics,
                                                positionMs = positionMs,
                                                prefs = prefs,
                                                offsetMs = songOffsetMs,
                                                controlsVisible = controlsVisible,
                                                onOffsetChange = {
                                                    songOffsetMs = it
                                                    prefsStore.saveLyricsOffset(song.id, it)
                                                },
                                                onOffsetReset = {
                                                    prefsStore.clearLyricsOffset(song.id)
                                                    songOffsetMs = prefs.lyricsOffsetMs
                                                },
                                                onPrefsChange = onPrefsChange,
                                                onLineClick = {
                                                    onSeek((it - songOffsetMs).coerceAtLeast(0))
                                                },
                                                onNext = onNext,
                                                onPrevious = onPrevious,
                                                onPlayPause = onPlayPause,
                                                onToggleControls = { controlsVisible = !controlsVisible },
                                            )
                                        }
                                    }
                                    if (controlsVisible) TextButton(
                                        onClick = { showManualLyrics = true },
                                        modifier = Modifier.align(Alignment.CenterHorizontally),
                                    ) { Text("Buscar letra manualmente / guardar .lrc") }
                                }
                            } else {
                                val coverScale by animateFloatAsState(
                                    targetValue = when {
                                        prefs.animationMode == 2 -> 1f
                                        isPlaying -> 1f
                                        prefs.animationMode == 1 -> 1f - 0.01f * prefs.animationIntensity
                                        else -> 1f - 0.04f * prefs.animationIntensity.coerceIn(0f, 1.5f)
                                    },
                                    animationSpec = androidx.compose.animation.core.tween(
                                        durationMillis = (400 / prefs.animationSpeed.coerceIn(0.25f, 2.5f)).toInt(),
                                    ),
                                    label = "portada-escala",
                                )
                                Artwork(
                                    song,
                                    Modifier.fillMaxWidth(designSpec.coverWidthFraction)
                                        .aspectRatio(designSpec.coverAspectRatio)
                                        .scale(coverScale)
                                        .shadow(
                                            elevation = designSpec.coverElevationDp,
                                            shape = designSpec.coverShape(),
                                        )
                                        .clip(designSpec.coverShape())
                                        .border(1.dp, tokens.accentRing, designSpec.coverShape()),
                                    round = designSpec.coverShapeKind == CoverShapeKind.CIRCLE || prefs.roundCover,
                                )
                            }
                        }
                    }
                }
                PlayerBlock.TITLE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            song.title,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = designSpec.titleSizeSp.sp,
                            ),
                            fontWeight = FontWeight(designSpec.titleWeight),
                            color = Color(titleArgb),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = designSpec.titleAlign,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (editMode) {
                            Spacer(Modifier.width(12.dp))
                            RainbowColorDot(
                                currentArgb = titleArgb,
                                contentDescription = "Color del título",
                            ) { colorTarget = TokenComponent.TITULO }
                        }
                    }
                }
                PlayerBlock.ARTIST -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${song.artist} · ${song.album}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(artistArgb),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (editMode) {
                            Spacer(Modifier.width(12.dp))
                            RainbowColorDot(
                                currentArgb = artistArgb,
                                contentDescription = "Color del artista",
                            ) { colorTarget = TokenComponent.ARTISTA }
                        }
                    }
                }
                PlayerBlock.LYRICS -> {
                    if (showLyrics) {
                        Column(
                            Modifier.fillMaxWidth()
                                .then(if (editMode) Modifier.height(320.dp) else Modifier.weight(1f)),
                        ) {
                            Box(Modifier.weight(1f)) {
                                ProvideScreenTokens(prefs, TokenScreen.LETRAS) {
                                    LyricsStage2View(
                                        song = song,
                                        lyrics = lyrics,
                                        loading = loadingLyrics,
                                        positionMs = positionMs,
                                        prefs = prefs,
                                        offsetMs = songOffsetMs,
                                        controlsVisible = controlsVisible,
                                        onOffsetChange = {
                                            songOffsetMs = it
                                            prefsStore.saveLyricsOffset(song.id, it)
                                        },
                                        onOffsetReset = {
                                            prefsStore.clearLyricsOffset(song.id)
                                            songOffsetMs = prefs.lyricsOffsetMs
                                        },
                                        onPrefsChange = onPrefsChange,
                                        onLineClick = {
                                            onSeek((it - songOffsetMs).coerceAtLeast(0))
                                        },
                                        onNext = onNext,
                                        onPrevious = onPrevious,
                                        onPlayPause = onPlayPause,
                                        onToggleControls = { controlsVisible = !controlsVisible },
                                    )
                                }
                            }
                            if (controlsVisible) TextButton(
                                onClick = { showManualLyrics = true },
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            ) { Text("Buscar letra manualmente / guardar .lrc") }
                        }
                    } else {
                        val currentLine = when (val l = lyrics) {
                            is LyricsResult.Synced -> l.lines
                                .lastOrNull { it.timeMs <= positionMs + songOffsetMs }?.text
                                ?: l.lines.firstOrNull()?.text
                            is LyricsResult.Plain -> l.text.lineSequence().firstOrNull()
                            LyricsResult.NotFound -> "Sin letra encontrada"
                            LyricsResult.Instrumental -> "Instrumental"
                            null -> if (loadingLyrics) "Buscando letra…" else "Letras"
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(tokens.component.cardRadius))
                                .background(tokens.glassCard.copy(alpha = 0.35f))
                                .border(1.dp, tokens.accentRing,
                                    RoundedCornerShape(tokens.component.cardRadius))
                                .clickable {
                                    showLyrics = true
                                    controlsVisible = !(prefs.lyricsMode == 5 && prefs.lyricsTapControls)
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                currentLine ?: "Letras",
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.semantic.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                "Toca para ver las letras completas",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.mutedText,
                            )
                        }
                    }
                }
                PlayerBlock.VISUALIZER -> {
                    if (prefs.visualizerEnabled && designSpec.visualizerKind != VisualizerKind.NONE) {
                        val vizConfig = remember(prefs) { visualizerConfigFromPrefs(prefs) }
                        VisualizerGalleryView(
                            style = VisualizerStyle.fromOrdinalOrDefault(prefs.visualizerStyle),
                            config = vizConfig,
                            isPlaying = isPlaying,
                        )
                    } else if (editMode) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (!prefs.visualizerEnabled) {
                                    "Visualizador desactivado en Avanzado"
                                } else {
                                    "El diseño de reproductor actual no usa visualizador"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.mutedText,
                                textAlign = TextAlign.Center,
                            )
                            if (!prefs.visualizerEnabled) TextButton(onClick = {
                                onPrefsChange(prefs.copy(visualizerEnabled = true))
                            }) { Text("Activar visualizador") }
                        }
                    }
                }
                PlayerBlock.INFO -> {
                    // Badge de fidelidad real + velocidad visible (1x de la
                    // referencia); tocar la velocidad la cicla y persiste.
                    var badge by remember(song.id, prefs) { mutableStateOf<String?>(null) }
                    LaunchedEffect(song.id, prefs) {
                        badge = withContext(Dispatchers.IO) {
                            runCatching { probeFidelity(lyricsContext, song, prefs).verdict }.getOrNull()
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        badge?.let { text ->
                            Text(
                                text,
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.semantic.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .border(1.dp, tokens.accentRing, RoundedCornerShape(50))
                                    .clickable { showFidelity = true }
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                        Text(
                            if (prefs.playbackSpeed == 1.0f) "1x"
                            else "${prefs.playbackSpeed}x".replace(".0x", "x"),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = tokens.semantic.text,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val next = speeds.firstOrNull { it > prefs.playbackSpeed + 0.001f }
                                        ?: speeds.first()
                                    onPrefsChange(prefs.copy(playbackSpeed = next))
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                PlayerBlock.SEEKBAR -> {
                    var scrubbing by remember { mutableStateOf<Float?>(null) }
                    Slider(
                        value = scrubbing ?: if (durationMs > 0) {
                            (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                        } else 0f,
                        onValueChange = { scrubbing = it },
                        onValueChangeFinished = {
                            scrubbing?.let { onSeek((it * durationMs).toLong()) }
                            scrubbing = null
                        },
                        modifier = Modifier.fillMaxWidth()
                            .then(if (prefs.progressStyle == 2) Modifier.height(20.dp) else Modifier),
                        colors = androidx.compose.material3.SliderDefaults.colors(
                            thumbColor = barTokens.semantic.accent,
                            activeTrackColor = if (prefs.progressStyle == 1) {
                                barTokens.semantic.accent
                            } else {
                                barTokens.semantic.bar
                            },
                            inactiveTrackColor = barTokens.semantic.border.copy(alpha = 0.45f),
                        ),
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatDuration(positionMs), style = MaterialTheme.typography.bodySmall,
                            color = barTokens.mutedText)
                        Text(formatDuration(durationMs), style = MaterialTheme.typography.bodySmall,
                            color = barTokens.mutedText)
                    }
                }
                PlayerBlock.CONTROLS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = controlTokens.component.controlSpacing),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (prefs.showShuffleRepeat) IconButton(onClick = onToggleShuffle) {
                            Icon(
                                Icons.Filled.Shuffle,
                                contentDescription = "Aleatorio",
                                tint = if (shuffle) controlTokens.semantic.accent
                                else controlTokens.mutedText,
                            )
                        }
                        IconButton(
                            onClick = onPrevious,
                            modifier = Modifier.size(controlTokens.component.controlSize).clip(CircleShape)
                                .background(controlTokens.glassCard.copy(alpha = 0.35f), CircleShape)
                                .border(1.dp, controlTokens.accentRing, CircleShape),
                        ) {
                            Icon(
                                Icons.Filled.SkipPrevious,
                                contentDescription = "Anterior",
                                modifier = Modifier.size(36.dp),
                            )
                        }
                        Box(
                            modifier = Modifier.size(controlTokens.component.playControlSize).clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            controlTokens.semantic.primary,
                                            controlTokens.semantic.accent,
                                        ),
                                    ),
                                )
                                .border(1.dp, controlTokens.accentRing, CircleShape)
                                .clickable { onPlayPause() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                                modifier = Modifier.size(42.dp),
                                tint = controlTokens.onPrimary,
                            )
                        }
                        IconButton(
                            onClick = onNext,
                            modifier = Modifier.size(controlTokens.component.controlSize).clip(CircleShape)
                                .background(controlTokens.glassCard.copy(alpha = 0.35f), CircleShape)
                                .border(1.dp, controlTokens.accentRing, CircleShape),
                        ) {
                            Icon(
                                Icons.Filled.SkipNext,
                                contentDescription = "Siguiente",
                                modifier = Modifier.size(36.dp),
                            )
                        }
                        if (prefs.showShuffleRepeat) IconButton(onClick = onCycleRepeat) {
                            Icon(
                                if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne
                                else Icons.Filled.Repeat,
                                contentDescription = "Repetir",
                                tint = if (repeatMode != Player.REPEAT_MODE_OFF) {
                                    controlTokens.semantic.accent
                                } else {
                                    controlTokens.mutedText
                                },
                            )
                        }
                    }
                }
                PlayerBlock.SECONDARY -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = showEq,
                            onClick = { showEq = true },
                            label = { Text("Ecualizador") },
                        )
                        FilterChip(
                            selected = showFidelity,
                            onClick = { showFidelity = true },
                            label = { Text("Fidelidad") },
                        )
                        FilterChip(
                            selected = showAdvanced,
                            onClick = { showAdvanced = true },
                            label = { Text("Avanzado") },
                        )
                        FilterChip(
                            selected = showLyrics,
                            onClick = {
                                showLyrics = !showLyrics
                                controlsVisible = !showLyrics ||
                                    !(prefs.lyricsMode == 5 && prefs.lyricsTapControls)
                            },
                            label = { Text(if (showLyrics) "Ver portada" else "Ver letras") },
                            leadingIcon = {
                                Icon(Icons.Filled.Lyrics, contentDescription = null,
                                    modifier = Modifier.size(18.dp))
                            },
                        )
                        FilterChip(
                            selected = editMode,
                            onClick = {
                                editMode = !editMode
                                if (editMode) {
                                    showLyrics = false
                                    controlsVisible = true
                                }
                            },
                            label = { Text("Editar diseño") },
                            leadingIcon = {
                                Icon(Icons.Filled.Edit, contentDescription = null,
                                    modifier = Modifier.size(18.dp))
                            },
                        )
                    }
                }
            }
        }
        if (editMode) {
            Column(
                modifier = Modifier.padding(padding).fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Toca + para añadir un bloque, usa las flechas para " +
                        "reordenar y × para quitar. El círculo arcoíris junto " +
                        "a título y artista cambia su color.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.mutedText,
                    textAlign = TextAlign.Center,
                )
                AddBlockButton { addAtIndex = 0 }
                if (blocks.isEmpty()) {
                    Text(
                        "Sin bloques: añade el primero con + o restablece el diseño.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.semantic.text,
                        textAlign = TextAlign.Center,
                    )
                }
                blocks.forEachIndexed { index, block ->
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .border(1.dp, tokens.accentRing, RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BlockEditHeader(
                            block = block,
                            canMoveUp = index > 0,
                            canMoveDown = index < blocks.lastIndex,
                            onMoveUp = {
                                onPrefsChange(prefs.withPlayerBlocks(movePlayerBlock(blocks, block, -1)))
                            },
                            onMoveDown = {
                                onPrefsChange(prefs.withPlayerBlocks(movePlayerBlock(blocks, block, 1)))
                            },
                            onRemove = {
                                onPrefsChange(prefs.withPlayerBlocks(removePlayerBlock(blocks, block)))
                            },
                        )
                        blockContent(block)
                    }
                    AddBlockButton { addAtIndex = index + 1 }
                }
                TextButton(onClick = {
                    onPrefsChange(
                        prefs.withPlayerBlocks(DEFAULT_PLAYER_BLOCKS)
                            .withComponentOverride(TokenComponent.TITULO, "text", null)
                            .withComponentOverride(TokenComponent.ARTISTA, "text", null),
                    )
                }) { Text("Restablecer diseño por defecto") }
                Spacer(Modifier.height(24.dp))
            }
        } else {
            // Fuera de edición manda la composición guardada. En letras a
            // pantalla casi completa solo se renderiza portada/letras.
            val visibleBlocks = if (showLyrics && !controlsVisible) {
                blocks.filter { it == PlayerBlock.COVER || it == PlayerBlock.LYRICS }
                    .ifEmpty { listOf(PlayerBlock.COVER) }
            } else blocks
            Column(
                modifier = Modifier.padding(padding).fillMaxSize()
                    .padding(
                        horizontal = if (showLyrics && !controlsVisible) 0.dp else 24.dp,
                        vertical = if (showLyrics && !controlsVisible) 0.dp else 8.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val hasFlex = visibleBlocks.any {
                    it == PlayerBlock.COVER || (it == PlayerBlock.LYRICS && showLyrics)
                }
                if (!hasFlex) Spacer(Modifier.weight(1f))
                visibleBlocks.forEachIndexed { index, block ->
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    blockContent(block)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        }
    }
    addAtIndex?.let { index ->
        AddBlockDialog(
            available = availablePlayerBlocks(blocks),
            onPick = { block ->
                onPrefsChange(prefs.withPlayerBlocks(addPlayerBlock(blocks, block, index)))
                addAtIndex = null
            },
            onDismiss = { addAtIndex = null },
        )
    }
    colorTarget?.let { target ->
        val isTitle = target == TokenComponent.TITULO
        PlayerTextColorDialog(
            label = if (isTitle) "título" else "artista",
            sampleText = if (isTitle) song.title else "${song.artist} · ${song.album}",
            argb = if (isTitle) titleArgb else artistArgb,
            hasOverride = prefs.componentOverrideArgb(target, "text") != null,
            onChange = { onPrefsChange(prefs.withComponentOverride(target, "text", it)) },
            onReset = { onPrefsChange(prefs.withComponentOverride(target, "text", null)) },
            onDismiss = { colorTarget = null },
        )
    }
    if (showManualLyrics) {
        ManualLyricsDialog(song = song, onDismiss = { showManualLyrics = false },
            onApplied = { lyrics = it; showManualLyrics = false })
    }
    if (showFidelity) {
        FidelityDialog(song = song, prefs = prefs, onDismiss = { showFidelity = false })
    }
    if (showEq) {
        EqualizerDialog(
            prefs = prefs,
            onDismiss = { showEq = false },
            onChange = onPrefsChange,
        )
    }
    if (showAdvanced) {
        AdvancedDialog(
            prefs = prefs,
            sleepRemainingMin = sleepRemainingMin,
            onSleepTimer = onSleepTimer,
            onDismiss = { showAdvanced = false },
            onChange = onPrefsChange,
        )
    }
}


/** Fase 7 (Objetivo 8): búsqueda manual en LRCLIB, elegir resultado y
 *  guardarlo como .lrc local; también pegar letra propia o borrar la guardada. */
@Composable
private fun ManualLyricsDialog(
    song: Song,
    onDismiss: () -> Unit,
    onApplied: (LyricsResult) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist) }
    var results by remember { mutableStateOf<List<LrclibCandidate>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var pasted by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buscar letra manualmente") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(value = title, onValueChange = { title = it },
                    label = { Text("Título") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = artist, onValueChange = { artist = it },
                    label = { Text("Artista") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = {
                    searching = true; msg = null
                    scope.launch {
                        results = searchLrclib(title.trim(), artist.trim())
                        searching = false
                        if (results.isEmpty()) msg = "Sin resultados en LRCLIB"
                    }
                }) { Text(if (searching) "Buscando…" else "Buscar en LRCLIB") }
                results.forEach { c ->
                    val kind = when {
                        c.instrumental -> "Instrumental"
                        !c.syncedLyrics.isNullOrBlank() -> "Sincronizada"
                        else -> "Texto plano"
                    }
                    Column(modifier = Modifier.fillMaxWidth().clickable {
                        if (c.instrumental) { msg = "Ese resultado es instrumental"; return@clickable }
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                saveManualLyrics(context, song, c.rawText())
                            }
                            if (ok) onApplied(c.toResult())
                            else msg = "No se pudo guardar la letra"
                        }
                    }.padding(vertical = 6.dp)) {
                        Text("${c.title} — ${c.artist}", style = MaterialTheme.typography.bodyMedium)
                        Text("${c.album} · ${formatDuration(c.durationSec * 1000L)} · $kind",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalDesignTokens.current.mutedText)
                    }
                }
                Text("O pega tu propia letra (con marcas [mm:ss] si es sincronizada)",
                    style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(value = pasted, onValueChange = { pasted = it },
                    label = { Text("Letra") }, modifier = Modifier.fillMaxWidth(),
                    minLines = 3, maxLines = 6)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        if (pasted.isBlank()) { msg = "Pega primero la letra"; return@TextButton }
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                saveManualLyrics(context, song, pasted.trim())
                            }
                            if (ok) {
                                val lines = parseLrc(pasted)
                                onApplied(
                                    if (lines.isNotEmpty())
                                        LyricsResult.Synced(lines, LyricsSource.MANUAL)
                                    else LyricsResult.Plain(pasted.trim(), LyricsSource.MANUAL),
                                )
                            } else msg = "No se pudo guardar la letra"
                        }
                    }) { Text("Guardar letra pegada") }
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { deleteManualLyrics(context, song) }
                            msg = "Letra guardada borrada; se volverá a buscar sola"
                        }
                    }) { Text("Borrar guardada") }
                }
                msg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = LocalDesignTokens.current.semantic.accent)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

/** Fase 6: crossfade, ReplayGain, velocidad, sleep timer y más. */
@Composable
fun AdvancedDialog(
    prefs: Prefs,
    sleepRemainingMin: Int = 0,
    onSleepTimer: (Int) -> Unit = {},
    onDismiss: () -> Unit,
    onChange: (Prefs) -> Unit,
) {
    val tokens = LocalDesignTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reproducción avanzada") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "Sin pausa entre canciones (gapless): activado por " +
                        "ExoPlayer al reproducir la cola.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.mutedText,
                )
                Text(
                    "Crossfade con solape real: ${prefs.crossfadeSec} s",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = prefs.crossfadeSec.toFloat(),
                    onValueChange = { onChange(prefs.copy(crossfadeSec = it.toInt())) },
                    valueRange = 0f..12f,
                    steps = 11,
                )
                Text("ReplayGain (etiquetas del archivo)", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Apagado", "Por canción", "Por álbum").forEachIndexed { i, name ->
                        FilterChip(
                            selected = prefs.replayGainMode == i,
                            onClick = { onChange(prefs.copy(replayGainMode = i)) },
                            label = { Text(name) },
                        )
                    }
                }
                Text(
                    "Fundido al reproducir/pausar: ${prefs.fadeMs} ms",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = prefs.fadeMs.toFloat(),
                    onValueChange = { onChange(prefs.copy(fadeMs = it.toInt())) },
                    valueRange = 0f..2000f,
                    steps = 19,
                )
                Text(
                    "Velocidad: ${"%.2f".format(prefs.playbackSpeed)}×",
                    style = MaterialTheme.typography.titleSmall,
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { speed ->
                        FilterChip(
                            selected = prefs.playbackSpeed == speed,
                            onClick = { onChange(prefs.copy(playbackSpeed = speed)) },
                            label = { Text("${speed}×") },
                        )
                    }
                }
                Text(
                    if (sleepRemainingMin > 0) {
                        "Temporizador de apagado: quedan $sleepRemainingMin min"
                    } else "Temporizador de apagado",
                    style = MaterialTheme.typography.titleSmall,
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0, 15, 30, 45, 60, 90).forEach { min ->
                        FilterChip(
                            selected = sleepRemainingMin == min,
                            onClick = { onSleepTimer(min) },
                            label = { Text(if (min == 0) "Apagado" else "$min min") },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Visualizador FFT y VU", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = prefs.visualizerEnabled,
                        onCheckedChange = { onChange(prefs.copy(visualizerEnabled = it)) },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Reanudar donde ibas", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Restaura cola y posición al abrir la app",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.mutedText,
                        )
                    }
                    Switch(
                        checked = prefs.resumeEnabled,
                        onCheckedChange = { onChange(prefs.copy(resumeEnabled = it)) },
                    )
                }
                Text(
                    "Sincronía de letras global: ${prefs.lyricsOffsetMs} ms " +
                        "(cada canción puede tener la suya en Aa)",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = prefs.lyricsOffsetMs.toFloat(),
                    onValueChange = { onChange(prefs.copy(lyricsOffsetMs = it.toInt())) },
                    valueRange = -5000f..5000f,
                    steps = 99,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
    )
}

@Composable
fun SettingsDialog(
    prefs: Prefs,
    allSongs: List<Song> = emptyList(),
    onDismiss: () -> Unit,
    onChange: (Prefs) -> Unit,
) {
    val tokens = LocalDesignTokens.current
    var showFolders by remember { mutableStateOf(false) }
    var showEqSettings by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var showAdvancedSettings by remember { mutableStateOf(false) }
    val settingsContext = androidx.compose.ui.platform.LocalContext.current
    val settingsScope = rememberCoroutineScope()
    var profileText by remember { mutableStateOf("") }
    var profileMsg by remember { mutableStateOf<String?>(null) }
    // Fase 7 (Objetivo 2): fondo con imagen propia vía selector del sistema.
    val bgPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            settingsScope.launch {
                val path = withContext(Dispatchers.IO) {
                    runCatching {
                        val dest = File(settingsContext.filesDir, "custom_background.img")
                        settingsContext.contentResolver.openInputStream(uri)?.use { input ->
                            dest.outputStream().use { input.copyTo(it) }
                        } ?: error("sin datos")
                        dest.absolutePath
                    }.getOrNull()
                }
                if (path != null) onChange(prefs.copy(backgroundStyle = 4, customBackgroundPath = path))
                else profileMsg = "No se pudo copiar la imagen"
            }
        }
    }
    // Fase 7 (Objetivo 2): exportar/importar perfil a archivo vía SAF.
    val profileExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            settingsScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        settingsContext.contentResolver.openOutputStream(uri)?.use {
                            it.write(prefs.toProfileJson().toByteArray())
                        } ?: error("sin salida")
                        true
                    }.getOrDefault(false)
                }
                profileMsg = if (ok) "Perfil guardado en archivo" else "No se pudo guardar el archivo"
            }
        }
    }
    val profileImport = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            settingsScope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        settingsContext.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                val imported = text?.let { prefs.applyProfileJson(it) }
                if (imported != null) { onChange(imported); profileMsg = "Perfil importado de archivo" }
                else profileMsg = "Archivo de perfil no válido"
            }
        }
    }
    var panelQuery by remember { mutableStateOf("") }
    var panelCategory by remember { mutableStateOf("Identidad") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Centro de personalización") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CustomizationPreview(prefs)
                OutlinedTextField(
                    value = panelQuery, onValueChange = { panelQuery = it },
                    label = { Text("Buscar ajustes…") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CustomCategories.forEach { cat ->
                        FilterChip(
                            selected = panelCategory == cat && panelQuery.isBlank(),
                            onClick = { panelCategory = cat; panelQuery = "" },
                            label = { Text(cat) },
                        )
                    }
                }
                CustomizationSections(prefs, panelCategory, panelQuery, onChange)
                if (categoryVisible("Tema", panelCategory, panelQuery)) {
                Text("Tema", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.SYSTEM,
                        onClick = { onChange(prefs.copy(themeMode = ThemeMode.SYSTEM)) },
                        label = { Text("Sistema") },
                    )
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.LIGHT,
                        onClick = { onChange(prefs.copy(themeMode = ThemeMode.LIGHT)) },
                        label = { Text("Claro") },
                    )
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.DARK,
                        onClick = { onChange(prefs.copy(themeMode = ThemeMode.DARK)) },
                        label = { Text("Oscuro") },
                    )
                    FilterChip(
                        selected = prefs.themeMode == ThemeMode.AMOLED,
                        onClick = { onChange(prefs.copy(themeMode = ThemeMode.AMOLED)) },
                        label = { Text("AMOLED") },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Color dinámico Material You", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Usa los colores de tu fondo de pantalla",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.mutedText,
                        )
                    }
                    Switch(
                        checked = prefs.dynamicColor,
                        onCheckedChange = { onChange(prefs.copy(dynamicColor = it)) },
                    )
                }

                if (!prefs.dynamicColor) {
                    Text("Color de la app", style = MaterialTheme.typography.titleSmall)
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("Morado", "Verde azulado", "Rojo", "Verde", "Naranja", "Azul", "Rosa")
                            .forEachIndexed { index, name ->
                                FilterChip(
                                    selected = prefs.seedIndex == index,
                                    onClick = { onChange(prefs.copy(seedIndex = index)) },
                                    label = { Text(name) },
                                )
                            }
                    }
                }

                } // fin Tema
                if (categoryVisible("Letras", panelCategory, panelQuery)) {
                Text(
                    "Tamaño general de las letras: ${(prefs.lyricsFontScale * 100).toInt()}% " +
                        "(modo, tamaños y colores: botón Aa en las letras)",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = prefs.lyricsFontScale,
                    onValueChange = { onChange(prefs.copy(lyricsFontScale = it)) },
                    valueRange = 0.5f..2.2f,
                )

                } // fin Letras
                if (categoryVisible("Biblioteca", panelCategory, panelQuery)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Portada redonda", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = prefs.roundCover,
                        onCheckedChange = { onChange(prefs.copy(roundCover = it)) },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Carpetas con nombre corto", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Muestra solo el último nombre de la carpeta",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.mutedText,
                        )
                    }
                    Switch(
                        checked = prefs.shortFolders,
                        onCheckedChange = { onChange(prefs.copy(shortFolders = it)) },
                    )
                }

                } // fin Biblioteca
                if (categoryVisible("Controles", panelCategory, panelQuery)) {
                Text("Forma de botones", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Píldora", "Redondos", "Cuadrados").forEachIndexed { i, name ->
                        FilterChip(
                            selected = prefs.buttonShape == i,
                            onClick = { onChange(prefs.copy(buttonShape = i)) },
                            label = { Text(name) },
                        )
                    }
                }
                } // fin Controles
                if (categoryVisible("Tipografía", panelCategory, panelQuery)) {
                Text("Tipografía", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Sistema", "Serif", "Mono", "Cursiva").forEachIndexed { i, name ->
                        FilterChip(
                            selected = prefs.fontStyle == i,
                            onClick = { onChange(prefs.copy(fontStyle = i)) },
                            label = { Text(name) },
                        )
                    }
                }
                } // fin Tipografía
                if (categoryVisible("Controles", panelCategory, panelQuery)) {
                Text("Esquinas de la interfaz", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Rectas", "Suaves", "Muy redondas").forEachIndexed { i, name ->
                        FilterChip(
                            selected = prefs.cornerStyle == i,
                            onClick = { onChange(prefs.copy(cornerStyle = i)) },
                            label = { Text(name) },
                        )
                    }
                }


                } // fin Controles
                if (categoryVisible("Tema", panelCategory, panelQuery)) {
                // ---- Fase 2: personalización extrema ----
                Text("Color personalizado", style = MaterialTheme.typography.titleSmall)
                Row(modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Usar mi color", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = prefs.customColorEnabled,
                        onCheckedChange = { onChange(prefs.copy(customColorEnabled = it)) })
                }
                if (prefs.customColorEnabled) {
                    val argb = prefs.customColorArgb
                    var r by remember(argb) { mutableStateOf(((argb shr 16) and 0xFF).toFloat()) }
                    var g by remember(argb) { mutableStateOf(((argb shr 8) and 0xFF).toFloat()) }
                    var b by remember(argb) { mutableStateOf((argb and 0xFF).toFloat()) }
                    var hex by remember(argb) { mutableStateOf("#%06X".format(argb and 0xFFFFFF)) }
                    fun applyRgb() {
                        val v = (0xFF000000 or (r.toInt().toLong() shl 16) or
                            (g.toInt().toLong() shl 8) or b.toInt().toLong()).toInt()
                        hex = "#%06X".format(v and 0xFFFFFF)
                        onChange(prefs.copy(customColorArgb = v))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                            .background(Color(argb)))
                        OutlinedTextField(value = hex, onValueChange = { input ->
                            hex = input
                            val clean = input.trim().removePrefix("#")
                            if (clean.length == 6) clean.toLongOrNull(16)?.let { v ->
                                onChange(prefs.copy(customColorArgb = (0xFF000000 or v).toInt()))
                            }
                        }, label = { Text("HEX #RRGGBB") }, singleLine = true,
                            modifier = Modifier.width(170.dp))
                    }
                    Text("Rojo ${r.toInt()}", style = MaterialTheme.typography.bodySmall)
                    Slider(value = r, onValueChange = { r = it }, onValueChangeFinished = { applyRgb() }, valueRange = 0f..255f)
                    Text("Verde ${g.toInt()}", style = MaterialTheme.typography.bodySmall)
                    Slider(value = g, onValueChange = { g = it }, onValueChangeFinished = { applyRgb() }, valueRange = 0f..255f)
                    Text("Azul ${b.toInt()}", style = MaterialTheme.typography.bodySmall)
                    Slider(value = b, onValueChange = { b = it }, onValueChangeFinished = { applyRgb() }, valueRange = 0f..255f)
                }

                } // fin Tema
                if (categoryVisible("Fondos", panelCategory, panelQuery)) {
                Text("Fondo del reproductor", style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Degradado", "Sólido", "AMOLED", "Portada difuminada", "Imagen propia").forEachIndexed { i, name ->
                        FilterChip(selected = prefs.backgroundStyle == i,
                            onClick = { onChange(prefs.copy(backgroundStyle = i)) },
                            label = { Text(name) })
                    }
                }
                TextButton(onClick = { bgPicker.launch("image/*") }) {
                    Text("Elegir imagen de fondo propia")
                }
                Text("Transparencia de superficies: ${(prefs.surfaceAlpha * 100).toInt()}%",
                    style = MaterialTheme.typography.titleSmall)
                Slider(value = prefs.surfaceAlpha,
                    onValueChange = { onChange(prefs.copy(surfaceAlpha = it)) },
                    valueRange = 0.4f..1f)

                } // fin Fondos
                if (categoryVisible("Reproductor", panelCategory, panelQuery)) {
                Text("Tamaño de controles", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Compacto", "Normal", "Grande").forEachIndexed { i, name ->
                        FilterChip(selected = prefs.controlSize == i,
                            onClick = { onChange(prefs.copy(controlSize = i)) },
                            label = { Text(name) })
                    }
                }
                Text("Diseño del reproductor", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Portada grande", "Minimalista", "Centrado").forEachIndexed { i, name ->
                        FilterChip(selected = prefs.playerLayout == i,
                            onClick = { onChange(prefs.copy(playerLayout = i)) },
                            label = { Text(name) })
                    }
                }
                } // fin Reproductor
                if (categoryVisible("Animaciones", panelCategory, panelQuery)) {
                Text("Animaciones", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Activadas", "Reducidas", "Desactivadas").forEachIndexed { i, name ->
                        FilterChip(selected = prefs.animationMode == i,
                            onClick = { onChange(prefs.copy(animationMode = i)) },
                            label = { Text(name) })
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Deslizar: siguiente/anterior", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = prefs.swipeGestures,
                        onCheckedChange = { onChange(prefs.copy(swipeGestures = it)) })
                }
                Row(modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Doble toque: reproducir/pausar", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = prefs.doubleTapGesture,
                        onCheckedChange = { onChange(prefs.copy(doubleTapGesture = it)) })
                }

                } // fin Animaciones
                if (categoryVisible("Biblioteca", panelCategory, panelQuery)) {
                Text("Biblioteca", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !prefs.libraryGrid,
                        onClick = { onChange(prefs.copy(libraryGrid = false)) },
                        label = { Text("Lista") })
                    FilterChip(selected = prefs.libraryGrid,
                        onClick = { onChange(prefs.copy(libraryGrid = true)) },
                        label = { Text("Cuadrícula") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Portada pequeña", "Normal", "Grande").forEachIndexed { i, name ->
                        FilterChip(selected = prefs.libraryCoverSize == i,
                            onClick = { onChange(prefs.copy(libraryCoverSize = i)) },
                            label = { Text(name) })
                    }
                }

                } // fin Biblioteca
                if (categoryVisible("Perfiles", panelCategory, panelQuery)) {
                Text("Perfil de personalización (JSON)", style = MaterialTheme.typography.titleSmall)
                val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        profileText = prefs.toProfileJson()
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(profileText))
                        profileMsg = "Perfil copiado al portapapeles"
                    }) { Text("Exportar y copiar") }
                    TextButton(onClick = {
                        val imported = prefs.applyProfileJson(profileText)
                        if (imported != null) {
                            onChange(imported); profileMsg = "Perfil importado"
                        } else profileMsg = "JSON no válido"
                    }) { Text("Importar") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { profileExport.launch("music-lyrics-perfil.json") }) {
                        Text("Guardar en archivo")
                    }
                    TextButton(onClick = { profileImport.launch(arrayOf("application/json", "text/plain")) }) {
                        Text("Importar de archivo")
                    }
                }
                OutlinedTextField(value = profileText, onValueChange = { profileText = it },
                    label = { Text("Pega aquí un perfil JSON para importar") },
                    modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6)
                profileMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = LocalDesignTokens.current.semantic.accent)
                }

                } // fin Perfiles
                if (categoryVisible("Audio", panelCategory, panelQuery)) {
                TextButton(onClick = { showFolders = true }) {
                    Text("Carpetas de música: elegir cuáles usar y cuáles apartar")
                }
                TextButton(onClick = { showEqSettings = true }) {
                    Text("Ecualizador y mejoras de audio")
                }
                TextButton(onClick = { showAdvancedSettings = true }) {
                    Text("Reproducción avanzada: fundido, ReplayGain, velocidad…")
                }
                TextButton(onClick = { showLicenses = true }) {
                    Text("Motor FFmpeg y licencias")
                }
                } // fin Audio
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
    )
    if (showFolders) {
        FolderSelectionDialog(
            prefs = prefs,
            allSongs = allSongs,
            onDismiss = { showFolders = false },
            onChange = onChange,
        )
    }
    if (showLicenses) {
        FfmpegLicensesDialog(onDismiss = { showLicenses = false })
    }
    if (showEqSettings) {
        EqualizerDialog(
            prefs = prefs,
            onDismiss = { showEqSettings = false },
            onChange = onChange,
        )
    }
    if (showAdvancedSettings) {
        AdvancedDialog(
            prefs = prefs,
            onDismiss = { showAdvancedSettings = false },
            onChange = onChange,
        )
    }
}

@Composable
fun FolderSelectionDialog(
    prefs: Prefs,
    allSongs: List<Song>,
    onDismiss: () -> Unit,
    onChange: (Prefs) -> Unit,
) {
    val tokens = LocalDesignTokens.current
    val folders = remember(allSongs) {
        allSongs.groupBy { it.folder }.toSortedMap()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Carpetas de música") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Solo carpetas elegidas", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Si está apagado, se usa todo excepto las carpetas apartadas",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.mutedText,
                        )
                    }
                    Switch(
                        checked = prefs.onlySelectedFolders,
                        onCheckedChange = { onChange(prefs.copy(onlySelectedFolders = it)) },
                    )
                }
                if (folders.isEmpty()) {
                    Text("No se detectaron carpetas con música.")
                }
                folders.forEach { (folder, list) ->
                    val used = prefs.isFolderUsed(folder)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(folder, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${list.size} canciones" +
                                    if (used) "" else " · apartada",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.mutedText,
                            )
                        }
                        Switch(
                            checked = used,
                            onCheckedChange = { include ->
                                onChange(
                                    if (prefs.onlySelectedFolders) {
                                        prefs.copy(
                                            includedFolders = if (include) {
                                                prefs.includedFolders + folder
                                            } else {
                                                prefs.includedFolders - folder
                                            },
                                        )
                                    } else {
                                        prefs.copy(
                                            excludedFolders = if (include) {
                                                prefs.excludedFolders - folder
                                            } else {
                                                prefs.excludedFolders + folder
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        onChange(
                            prefs.copy(
                                excludedFolders = emptySet(),
                                includedFolders = folders.keys.toSet(),
                            ),
                        )
                    }) { Text("Usar todas") }
                    TextButton(onClick = {
                        onChange(
                            prefs.copy(
                                excludedFolders = folders.keys.toSet(),
                                includedFolders = emptySet(),
                            ),
                        )
                    }) { Text("Apartar todas") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

@Composable
private fun dspSlider(
    label: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    format: (Int) -> String,
    onChange: (Int) -> Unit,
) {
    val tokens = LocalDesignTokens.current
    Text(
        "$label: ${format(value)}",
        style = MaterialTheme.typography.titleSmall,
        color = tokens.semantic.text,
    )
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.toInt()) },
        valueRange = range,
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = tokens.semantic.accent,
            activeTrackColor = tokens.semantic.bar,
            inactiveTrackColor = tokens.semantic.border.copy(alpha = 0.45f),
        ),
    )
}

@Composable
fun EqualizerDialog(
    prefs: Prefs,
    onDismiss: () -> Unit,
    onChange: (Prefs) -> Unit,
) {
    val bands = remember { AudioFx.bandInfo() }
    var showDiagnostics by remember { mutableStateOf(false) }
    if (showDiagnostics) {
        AudioDiagnosticsDialog(prefs) { showDiagnostics = false }
    }
    fun update(new: Prefs) {
        onChange(new)
        AudioFx.apply(new)
    }
    // EQ: herencia Global->Reproductor->Barras para sliders y barras.
    ProvideScreenTokens(prefs, TokenScreen.REPRODUCTOR, TokenComponent.BARRAS) {
    val eqTokens = LocalDesignTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ecualizador y mejoras de audio") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Mejoras de audio", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = prefs.eqEnabled,
                        onCheckedChange = { update(prefs.copy(eqEnabled = it)) },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Motor DSP propio (C++)", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = prefs.dspEnabled,
                        onCheckedChange = {
                            update(prefs.copy(dspEnabled = it, eqEnabled = true))
                        },
                    )
                }
                Text(
                    if (prefs.dspEnabled) {
                        "Procesamiento propio en tiempo real: EQ gráfico/paramétrico " +
                            "real con biquads, shelves, balance, ancho estéreo, " +
                            "crossfeed, compresor y limitador. Los efectos del " +
                            "sistema quedan apagados para no duplicar."
                    } else {
                        "Apagado: se usan los efectos del sistema Android."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = eqTokens.mutedText,
                )
                // Etapa 1: diagnóstico de cortes con números y reporte.
                TextButton(onClick = { showDiagnostics = true }) {
                    Text("Diagnóstico de audio")
                }
                // Fase 5: perfiles por salida
                val profileContext = androidx.compose.ui.platform.LocalContext.current
                val profileStore = remember { AudioProfileStore(profileContext) }
                var autoSwitch by remember { mutableStateOf(profileStore.autoSwitch) }
                var customNames by remember { mutableStateOf(profileStore.customNames()) }
                var newProfileName by remember { mutableStateOf("") }
                val currentOutput = remember { OutputDetector.current(profileContext) }
                Text(
                    "Perfiles por salida · ahora: ${currentOutput.label}",
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Cambiar perfil al cambiar salida")
                    Switch(
                        checked = autoSwitch,
                        onCheckedChange = {
                            autoSwitch = it
                            profileStore.autoSwitch = it
                            if (it) update(OutputDetector.syncProfile(profileContext))
                        },
                    )
                }
                Text(
                    "Cada salida guarda su EQ y DSP. Al conectar audífonos, " +
                        "Bluetooth o DAC USB se carga su perfil solo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = eqTokens.mutedText,
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutputKind.entries.forEach { kind ->
                        FilterChip(
                            selected = kind == currentOutput,
                            onClick = {
                                // Guardar en esa salida el ajuste actual, o
                                // cargar el suyo si ya tenía uno guardado.
                                val saved = profileStore.profileFor(kind)
                                if (saved != null && kind != currentOutput) {
                                    update(prefs.withAudioProfile(saved))
                                } else {
                                    profileStore.saveFor(kind, prefs.toAudioProfile())
                                }
                            },
                            label = {
                                Text(
                                    kind.label +
                                        if (profileStore.profileFor(kind) != null) " ✓" else "",
                                )
                            },
                        )
                    }
                }
                if (customNames.isNotEmpty()) {
                    Text("Mis perfiles", style = MaterialTheme.typography.titleSmall)
                    customNames.forEach { name ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(name)
                            Row {
                                TextButton(onClick = {
                                    profileStore.customProfile(name)?.let {
                                        update(prefs.withAudioProfile(it))
                                    }
                                }) { Text("Cargar") }
                                TextButton(onClick = {
                                    profileStore.deleteCustom(name)
                                    customNames = profileStore.customNames()
                                }) { Text("Borrar") }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        label = { Text("Nombre del perfil") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val name = newProfileName.trim()
                            if (name.isNotEmpty()) {
                                profileStore.saveCustom(name, prefs.toAudioProfile())
                                customNames = profileStore.customNames()
                                newProfileName = ""
                            }
                        },
                    ) { Text("Guardar") }
                }
                if (prefs.dspEnabled) {
                    dspSlider("Preamp DSP", prefs.dspPreampMb, -1500f..1500f,
                        { "${if (it > 0) "+" else ""}${it / 100} dB" }) {
                        update(prefs.copy(eqEnabled = true, dspPreampMb = it))
                    }
                    dspSlider("Graves (shelf)", prefs.dspBassMb, -1200f..1200f,
                        { "${if (it > 0) "+" else ""}${it / 100} dB" }) {
                        update(prefs.copy(eqEnabled = true, dspBassMb = it))
                    }
                    dspSlider("Agudos (shelf)", prefs.dspTrebleMb, -1200f..1200f,
                        { "${if (it > 0) "+" else ""}${it / 100} dB" }) {
                        update(prefs.copy(eqEnabled = true, dspTrebleMb = it))
                    }
                    dspSlider("Balance", prefs.dspBalance, -100f..100f,
                        { if (it == 0) "centro" else if (it < 0) "izquierda ${-it}%" else "derecha $it%" }) {
                        update(prefs.copy(eqEnabled = true, dspBalance = it))
                    }
                    dspSlider("Ancho estéreo", prefs.dspWidth, 0f..200f,
                        { "$it%" }) {
                        update(prefs.copy(eqEnabled = true, dspWidth = it))
                    }
                    dspSlider("Crossfeed (audífonos)", prefs.dspCrossfeed, 0f..100f,
                        { "$it%" }) {
                        update(prefs.copy(eqEnabled = true, dspCrossfeed = it))
                    }
                    dspSlider("Compresor suave", prefs.dspCompressor, 0f..100f,
                        { "$it%" }) {
                        update(prefs.copy(eqEnabled = true, dspCompressor = it))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Limitador anti-clipping", style = MaterialTheme.typography.titleSmall)
                        Switch(
                            checked = prefs.dspLimiter,
                            onCheckedChange = { update(prefs.copy(dspLimiter = it)) },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Normalización automática", style = MaterialTheme.typography.titleSmall)
                        Switch(
                            checked = prefs.dspNormalize,
                            onCheckedChange = { update(prefs.copy(dspNormalize = it)) },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Filtro FIR fase lineal", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Paso bajo FIR de 63 coeficientes; suaviza el extremo agudo sin torcer la fase",
                                style = MaterialTheme.typography.bodySmall,
                                color = eqTokens.mutedText,
                            )
                        }
                        Switch(
                            checked = prefs.dspFirEnabled,
                            onCheckedChange = { update(prefs.copy(dspFirEnabled = it)) },
                        )
                    }
                    if (prefs.dspFirEnabled) {
                        dspSlider("Corte FIR", prefs.dspFirCutoffKhz, 8f..20f,
                            { "$it kHz" }) {
                            update(prefs.copy(dspFirCutoffKhz = it))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !prefs.eqParametric,
                        onClick = { update(prefs.copy(eqParametric = false)) },
                        label = { Text("Gráfico") },
                    )
                    FilterChip(
                        selected = prefs.eqParametric,
                        onClick = {
                            val points = parseParametric(prefs.parametricBands)
                            update(
                                prefs.copy(
                                    eqParametric = true,
                                    eqEnabled = true,
                                    eqPreset = "Paramétrico",
                                    eqBandsMb = parametricToBands(points, bands),
                                ),
                            )
                        },
                        label = { Text("Paramétrico") },
                    )
                }
                if (prefs.eqParametric) {
                    Text(
                        if (prefs.dspEnabled) {
                            "Curva paramétrica real: cada punto es un filtro biquad " +
                                "del motor DSP propio, sin pasar por las bandas del sistema."
                        } else {
                            "Curva paramétrica: frecuencia, ganancia y Q por punto. " +
                                "Con los efectos del sistema la curva se traduce a " +
                                "las bandas del dispositivo; activa el motor DSP " +
                                "propio para filtros reales."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = eqTokens.mutedText,
                    )
                    val points = parseParametric(prefs.parametricBands)
                    points.forEachIndexed { index, point ->
                        fun changePoint(newPoint: Triple<Int, Int, Int>) {
                            val newPoints = points.toMutableList()
                            newPoints[index] = newPoint
                            update(
                                prefs.copy(
                                    eqEnabled = true,
                                    eqPreset = "Paramétrico",
                                    parametricBands = formatParametric(newPoints),
                                    eqBandsMb = parametricToBands(newPoints, bands),
                                ),
                            )
                        }
                        Text(
                            "Punto ${index + 1}: ${point.first} Hz · " +
                                "${if (point.second > 0) "+" else ""}${point.second / 100} dB · " +
                                "Q ${point.third / 10.0}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text("Frecuencia", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = kotlin.math.log10(point.first.toFloat()),
                            onValueChange = { v ->
                                val freq = Math.pow(10.0, v.toDouble()).toInt()
                                    .coerceIn(20, 20000)
                                changePoint(Triple(freq, point.second, point.third))
                            },
                            valueRange = kotlin.math.log10(20f)..kotlin.math.log10(20000f),
                        )
                        Text("Ganancia", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = point.second.toFloat(),
                            onValueChange = { v ->
                                changePoint(Triple(point.first, v.toInt(), point.third))
                            },
                            valueRange = -1500f..1500f,
                        )
                        Text("Q (ancho)", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = point.third.toFloat(),
                            onValueChange = { v ->
                                changePoint(Triple(point.first, point.second, v.toInt()))
                            },
                            valueRange = 3f..80f,
                        )
                    }
                }
                Text("Presets", style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EqPresets.keys.forEach { name ->
                        FilterChip(
                            selected = prefs.eqPreset == name,
                            onClick = {
                                update(
                                    prefs.copy(
                                        eqEnabled = true,
                                        eqParametric = false,
                                        eqPreset = name,
                                        eqBandsMb = presetForBands(name, bands.size),
                                    ),
                                )
                            },
                            label = { Text(name) },
                        )
                    }
                }
                AdvancedEqPresetGallery(
                    currentPrefs = prefs,
                    bandCount = bands.size,
                    onApply = { preset, bandsMb ->
                        update(prefs.withAdvancedEqPreset(preset, bandsMb))
                    },
                )
                AdvancedEqEffectHelp()
                if (!prefs.eqParametric) bands.forEach { band ->
                    val level = prefs.eqBandsMb.getOrElse(band.index) { 0 }
                    val label = if (band.centerFreqHz >= 1000) {
                        "${band.centerFreqHz / 1000} kHz"
                    } else {
                        "${band.centerFreqHz} Hz"
                    }
                    Text(
                        "$label · ${if (level > 0) "+" else ""}${level / 100} dB",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Slider(
                        value = level.toFloat(),
                        onValueChange = { v ->
                            val newBands = MutableList(bands.size) { i ->
                                prefs.eqBandsMb.getOrElse(i) { 0 }
                            }
                            newBands[band.index] = v.toInt()
                            update(
                                prefs.copy(
                                    eqEnabled = true,
                                    eqPreset = "Personalizado",
                                    eqBandsMb = newBands,
                                ),
                            )
                        },
                        valueRange = band.minMb.toFloat()..band.maxMb.toFloat(),
                        colors = androidx.compose.material3.SliderDefaults.colors(
                            thumbColor = eqTokens.semantic.accent,
                            activeTrackColor = eqTokens.semantic.bar,
                            inactiveTrackColor = eqTokens.semantic.border.copy(alpha = 0.45f),
                        ),
                    )
                }
                Text(
                    "Graves (bass boost): ${prefs.bassBoost / 10}%",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = prefs.bassBoost.toFloat(),
                    onValueChange = {
                        update(prefs.copy(eqEnabled = true, bassBoost = it.toInt()))
                    },
                    valueRange = 0f..1000f,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = eqTokens.semantic.accent,
                        activeTrackColor = eqTokens.semantic.bar,
                        inactiveTrackColor = eqTokens.semantic.border.copy(alpha = 0.45f),
                    ),
                )
                Text(
                    "Espacial (virtualizer${if (prefs.dspEnabled) " → ancho DSP" else ""}): ${prefs.virtualizer / 10}%",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = prefs.virtualizer.toFloat(),
                    onValueChange = {
                        update(prefs.copy(eqEnabled = true, virtualizer = it.toInt()))
                    },
                    valueRange = 0f..1000f,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = eqTokens.semantic.accent,
                        activeTrackColor = eqTokens.semantic.bar,
                        inactiveTrackColor = eqTokens.semantic.border.copy(alpha = 0.45f),
                    ),
                )
                Text(
                    "Preamp / volumen extra: ${if (prefs.loudnessMb > 0) "+" else ""}" +
                        "${prefs.loudnessMb / 100} dB",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = prefs.loudnessMb.toFloat(),
                    onValueChange = {
                        update(prefs.copy(eqEnabled = true, loudnessMb = it.toInt()))
                    },
                    valueRange = -1000f..1500f,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = eqTokens.semantic.accent,
                        activeTrackColor = eqTokens.semantic.bar,
                        inactiveTrackColor = eqTokens.semantic.border.copy(alpha = 0.45f),
                    ),
                )
                Text(
                    "Efectos del sistema Android sobre la reproducción. " +
                        "Sube el preamp con cuidado para no saturar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = eqTokens.mutedText,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
    }
}

@Composable
fun FfmpegLicensesDialog(onDismiss: () -> Unit) {
    val versions = remember { FfmpegNative.versions() }
    val decoders = remember { FfmpegNative.supportedDecoders() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Motor FFmpeg y licencias") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(versions, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Formatos que intentará FFmpeg (los que Android no abre): " +
                        FfmpegNative.ffmpegExtensions.joinToString(", ") { ".$it" } +
                        ". Se decodifican a WAV en caché y los reproduce el " +
                        "reproductor normal, con el DSP incluido. Hasta " +
                        "probarlos en este teléfono no se dan por compatibles.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (decoders.isNotEmpty()) {
                    Text(
                        "Decodificadores de audio disponibles: " +
                            decoders.joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    FfmpegNative.LICENSE_NOTICE.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDesignTokens.current.mutedText,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
    )
}


/** Puntos paramétricos: Triple(frecuencia Hz, ganancia milibeles, Q*10). */
fun parseParametric(raw: String): List<Triple<Int, Int, Int>> {
    val parsed = raw.split(";").mapNotNull { part ->
        val nums = part.split(",").mapNotNull { it.trim().toIntOrNull() }
        if (nums.size == 3) Triple(nums[0], nums[1], nums[2]) else null
    }
    return parsed.ifEmpty {
        listOf(60, 230, 910, 3600, 14000).map { Triple(it, 0, 10) }
    }
}

fun formatParametric(points: List<Triple<Int, Int, Int>>): String =
    points.joinToString(";") { "${it.first},${it.second},${it.third}" }

/**
 * Traduce la curva paramétrica a las bandas fijas del ecualizador del
 * sistema: cada punto aporta una campana gaussiana en escala logarítmica
 * de frecuencia, con ancho según Q. No es DSP propio; el procesamiento
 * sigue siendo el ecualizador de Android.
 */
fun parametricToBands(
    points: List<Triple<Int, Int, Int>>,
    bands: List<AudioFx.BandInfo>,
): List<Int> = bands.map { band ->
    var total = 0.0
    val bandLog = kotlin.math.log10(band.centerFreqHz.coerceAtLeast(20).toDouble())
    for ((freq, gainMb, q10) in points) {
        val q = (q10 / 10.0).coerceIn(0.3, 8.0)
        val sigma = 0.5 / q
        val dist = bandLog - kotlin.math.log10(freq.coerceAtLeast(20).toDouble())
        total += gainMb * kotlin.math.exp(-(dist * dist) / (2 * sigma * sigma))
    }
    total.toInt().coerceIn(band.minMb, band.maxMb)
}
