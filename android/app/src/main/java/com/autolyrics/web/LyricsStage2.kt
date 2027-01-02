@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.autolyrics.web

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot

// ── Etapa 2: letras ──────────────────────────────────────────────────────────
// Modo 1 (inmersivo) es el predeterminado: fondo morado profundo, línea
// actual blanca y gigante alineada a la izquierda, siguientes atenuadas.
// Los demás modos comparten el mismo motor y los mismos ajustes.

val LYRICS_MODES = listOf(
    "Karaoke clásico", "Inmersivo", "Lectura", "Minimalista",
    "Cine", "Pantalla completa", "Por palabra",
)

/** Al elegir modo se aplica su estilo base; después todo se puede ajustar. */
fun Prefs.withLyricsModePreset(mode: Int): Prefs = when (mode) {
    0 -> copy( // Karaoke clásico: centrado, actual verde, offset a mano
        lyricsMode = 0, lyricsAlign = 1, lyricsCurrentSp = 30f,
        lyricsPrevSp = 20f, lyricsNextSp = 20f, lyricsWeight = 700,
        lyricsLineSpacing = 1.2f, lyricsMarginDp = 20,
        lyricsColorCurrent = 0xFF00E676.toInt(),
        lyricsColorPrev = 0x8CFFFFFF.toInt(),
        lyricsColorNext = 0xB3FFFFFF.toInt(),
        lyricsColorHighlight = 0xFFFFEB3B.toInt(),
        lyricsShadow = true, lyricsOutline = false,
        lyricsAutoHideControls = false,
    )
    2 -> copy( // Lectura: papel claro, texto tranquilo, sin gigante
        lyricsMode = 2, lyricsAlign = 0, lyricsCurrentSp = 22f,
        lyricsPrevSp = 20f, lyricsNextSp = 20f, lyricsWeight = 500,
        lyricsLineSpacing = 1.5f, lyricsMarginDp = 28,
        lyricsColorCurrent = 0xFF1C1B1F.toInt(),
        lyricsColorPrev = 0x8C1C1B1F.toInt(),
        lyricsColorNext = 0xB31C1B1F.toInt(),
        lyricsColorHighlight = 0xFF6750A4.toInt(),
        lyricsShadow = false, lyricsOutline = false,
        lyricsAutoHideControls = false,
    )
    3 -> copy( // Minimalista: solo anterior / actual / siguiente
        lyricsMode = 3, lyricsAlign = 1, lyricsCurrentSp = 28f,
        lyricsPrevSp = 18f, lyricsNextSp = 18f, lyricsWeight = 600,
        lyricsLineSpacing = 1.3f, lyricsMarginDp = 32,
        lyricsColorCurrent = 0xFFFFFFFF.toInt(),
        lyricsColorPrev = 0x66FFFFFF.toInt(),
        lyricsColorNext = 0x80FFFFFF.toInt(),
        lyricsColorHighlight = 0xFFD0BCFF.toInt(),
        lyricsShadow = false, lyricsOutline = false,
        lyricsAutoHideControls = true,
    )
    4 -> copy( // Cine: subtítulo serif sobre portada difuminada
        lyricsMode = 4, lyricsAlign = 1, lyricsCurrentSp = 30f,
        lyricsPrevSp = 18f, lyricsNextSp = 18f, lyricsWeight = 500,
        lyricsLineSpacing = 1.35f, lyricsMarginDp = 36,
        lyricsColorCurrent = 0xFFFFFFFF.toInt(),
        lyricsColorPrev = 0x80FFFFFF.toInt(),
        lyricsColorNext = 0x99FFFFFF.toInt(),
        lyricsColorHighlight = 0xFFFFD54F.toInt(),
        lyricsShadow = true, lyricsOutline = false,
        lyricsAutoHideControls = true,
    )
    5 -> copy( // Pantalla completa: inmersivo aún más grande, sin controles
        lyricsMode = 5, lyricsAlign = 0, lyricsCurrentSp = 44f,
        lyricsPrevSp = 24f, lyricsNextSp = 28f, lyricsWeight = 700,
        lyricsLineSpacing = 1.15f, lyricsMarginDp = 20,
        lyricsColorCurrent = 0xFFFFFFFF.toInt(),
        lyricsColorPrev = 0x8CFFFFFF.toInt(),
        lyricsColorNext = 0xB3FFFFFF.toInt(),
        lyricsColorHighlight = 0xFFD0BCFF.toInt(),
        lyricsShadow = true, lyricsOutline = false,
        lyricsAutoHideControls = true,
    )
    6 -> copy( // Por palabra (solo si la fuente trae marcas por palabra)
        lyricsMode = 6, lyricsAlign = 1, lyricsCurrentSp = 34f,
        lyricsPrevSp = 22f, lyricsNextSp = 22f, lyricsWeight = 700,
        lyricsLineSpacing = 1.25f, lyricsMarginDp = 24,
        lyricsColorCurrent = 0xFFFFFFFF.toInt(),
        lyricsColorPrev = 0x8CFFFFFF.toInt(),
        lyricsColorNext = 0xB3FFFFFF.toInt(),
        lyricsColorHighlight = 0xFFFFD54F.toInt(),
        lyricsShadow = true, lyricsOutline = false,
        lyricsAutoHideControls = true,
    )
    else -> copy( // 1 Inmersivo (Modo 1, predeterminado)
        lyricsMode = 1, lyricsAlign = 0, lyricsCurrentSp = 40f,
        lyricsPrevSp = 24f, lyricsNextSp = 26f, lyricsWeight = 700,
        lyricsLineSpacing = 1.15f, lyricsMarginDp = 24,
        lyricsColorCurrent = 0xFFFFFFFF.toInt(),
        lyricsColorPrev = 0x8CFFFFFF.toInt(),
        lyricsColorNext = 0xB3FFFFFF.toInt(),
        lyricsColorHighlight = 0xFFD0BCFF.toInt(),
        lyricsShadow = true, lyricsOutline = false,
        lyricsAutoHideControls = true,
    )
}

private fun lyricsAlignOf(prefs: Prefs): TextAlign = when (prefs.lyricsAlign) {
    1 -> TextAlign.Center
    2 -> TextAlign.End
    else -> TextAlign.Start
}

private fun lyricsBoxAlignment(prefs: Prefs): Alignment.Horizontal = when (prefs.lyricsAlign) {
    1 -> Alignment.CenterHorizontally
    2 -> Alignment.End
    else -> Alignment.Start
}

@Composable
private fun LyricText(
    text: AnnotatedString,
    sizeSp: Float,
    color: Color,
    prefs: Prefs,
    modifier: Modifier = Modifier,
    weight: Int = prefs.lyricsWeight,
) {
    val cine = prefs.lyricsMode == 4
    val style = TextStyle(
        fontSize = (sizeSp * prefs.lyricsFontScale).sp,
        lineHeight = (sizeSp * prefs.lyricsFontScale * prefs.lyricsLineSpacing * 1.15f).sp,
        fontWeight = FontWeight(weight.coerceIn(100, 900)),
        fontFamily = if (cine) FontFamily.Serif else FontFamily.Default,
        fontStyle = if (cine) FontStyle.Italic else FontStyle.Normal,
        textAlign = lyricsAlignOf(prefs),
        shadow = if (prefs.lyricsShadow) {
            Shadow(Color.Black.copy(alpha = 0.65f), Offset(0f, 3f), blurRadius = 10f)
        } else null,
    )
    Box(modifier) {
        if (prefs.lyricsOutline) {
            // Contorno: misma letra en trazo oscuro detrás del relleno.
            Text(
                text = text,
                style = style.copy(
                    drawStyle = Stroke(width = (sizeSp / 9f).coerceIn(1.5f, 5f)),
                    shadow = null,
                ),
                color = Color.Black.copy(alpha = 0.85f),
            )
        }
        Text(text = text, style = style, color = color)
    }
}

/** Línea actual con palabras: cantadas en color de resaltado. Solo se usa
 *  cuando la fuente trae marcas por palabra; si no, línea completa. */
private fun wordAnnotated(line: LyricLine, positionMs: Long, prefs: Prefs): AnnotatedString {
    if (line.words.isEmpty()) return AnnotatedString(line.text.ifBlank { "♪" })
    return buildAnnotatedString {
        for (w in line.words) {
            val sung = w.timeMs <= positionMs
            withStyle(
                SpanStyle(
                    color = if (sung) Color(prefs.lyricsColorHighlight)
                    else Color(prefs.lyricsColorCurrent).copy(alpha = 0.45f),
                ),
            ) { append(w.text) }
        }
    }
}

@Composable
fun LyricsStage2View(
    song: Song,
    lyrics: LyricsResult?,
    loading: Boolean,
    positionMs: Long,
    prefs: Prefs,
    offsetMs: Int,
    controlsVisible: Boolean,
    onOffsetChange: (Int) -> Unit,
    onOffsetReset: () -> Unit,
    onPrefsChange: (Prefs) -> Unit,
    onLineClick: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onToggleControls: () -> Unit,
) {
    var showSettings by remember { mutableStateOf(false) }
    var lastUiTapAt by remember { mutableStateOf(0L) }
    val wrappedLineClick: (Long) -> Unit = {
        lastUiTapAt = System.currentTimeMillis(); onLineClick(it)
    }
    val wrappedOffsetChange: (Int) -> Unit = {
        lastUiTapAt = System.currentTimeMillis(); onOffsetChange(it)
    }
    val effectiveMs = positionMs + offsetMs
    val mode = prefs.lyricsMode
    // V4 Bloque 1: tokens Global->Letras. Los presets de modo (karaoke,
    // papel, cine, inmersivo) son defaults legítimos; un override de
    // pantalla Letras en el Studio manda sobre el preset.
    val tokens = LocalDesignTokens.current
    val hasBgOverride = prefs.screenOverrideArgb(TokenScreen.LETRAS, "background") != null ||
        prefs.screenOverrideArgb(TokenScreen.LETRAS, "gradientStart") != null ||
        prefs.screenOverrideArgb(TokenScreen.LETRAS, "gradientEnd") != null
    val hasTextOverride = prefs.screenOverrideArgb(TokenScreen.LETRAS, "text") != null
    val headerColor = when {
        hasTextOverride -> tokens.semantic.text.copy(alpha = 0.85f)
        mode == 2 -> Color(0xFF6750A4)
        else -> Color.White.copy(alpha = 0.75f)
    }

    // Gestos configurables. Se observan en fase inicial sin consumir, para
    // no pelear con el scroll vertical de la lista.
    val curPrefs by rememberUpdatedState(prefs)
    val curOnPrefs by rememberUpdatedState(onPrefsChange)
    val curNext by rememberUpdatedState(onNext)
    val curPrev by rememberUpdatedState(onPrevious)
    val gestureModifier = Modifier.pointerInput(
        prefs.lyricsPinchZoom, prefs.lyricsSwipeSong,
    ) {
        var prevPinchDist = 0f
        var downX = 0f; var downY = 0f; var downTime = 0L; var tracking = false
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }
                if (curPrefs.lyricsPinchZoom && pressed.size >= 2) {
                    val d = hypot(
                        pressed[0].position.x - pressed[1].position.x,
                        pressed[0].position.y - pressed[1].position.y,
                    )
                    if (prevPinchDist > 0f && d > 0f) {
                        val ratio = d / prevPinchDist
                        if (abs(ratio - 1f) > 0.01f) {
                            val scale = (curPrefs.lyricsFontScale * ratio)
                                .coerceIn(0.5f, 2.2f)
                            curOnPrefs(curPrefs.copy(lyricsFontScale = scale))
                        }
                    }
                    prevPinchDist = d
                    tracking = false
                } else {
                    prevPinchDist = 0f
                    val first = event.changes.firstOrNull()
                    if (first != null) {
                        if (first.pressed && !first.previousPressed && pressed.size == 1) {
                            downX = first.position.x; downY = first.position.y
                            downTime = first.uptimeMillis; tracking = true
                        } else if (!first.pressed && first.previousPressed && tracking) {
                            tracking = false
                            if (curPrefs.lyricsSwipeSong) {
                                val dx = first.position.x - downX
                                val dy = first.position.y - downY
                                val dt = first.uptimeMillis - downTime
                                if (abs(dx) > 170f && abs(dy) < 100f && dt < 700) {
                                    if (dx < 0) curNext() else curPrev()
                                }
                            }
                        }
                    }
                }
            }
        }
    }.pointerInput(prefs.lyricsTapControls, prefs.lyricsDoubleTapPause) {
        if (prefs.lyricsTapControls || prefs.lyricsDoubleTapPause) {
            detectTapGestures(
                onTap = if (prefs.lyricsTapControls) {
                    {
                        if (System.currentTimeMillis() - lastUiTapAt > 400) {
                            onToggleControls()
                        }
                    }
                } else null,
                onDoubleTap = if (prefs.lyricsDoubleTapPause) {
                    { onPlayPause() }
                } else null,
            )
        }
    }

    val background = if (hasBgOverride) {
        Modifier.background(
            Brush.verticalGradient(
                listOf(tokens.semantic.gradientStart, tokens.semantic.background),
            ),
        )
    } else when (mode) {
        0 -> Modifier.background(
            Brush.verticalGradient(listOf(Color(0xFF0B1F14), Color(0xFF050A07))),
        )
        2 -> Modifier.background(Color(0xFFF7F2EA))
        3 -> Modifier.background(Color.Black)
        4 -> Modifier.background(Color.Black)
        else -> Modifier.background( // morado inmersivo de la referencia
            Brush.verticalGradient(
                listOf(Color(0xFF3B0A63), Color(0xFF22043F), Color(0xFF12001F)),
            ),
        )
    }

    Box(
        modifier = Modifier.fillMaxSize()
            .clip(RoundedCornerShape(if (controlsVisible) 24.dp else 0.dp))
            .then(background)
            .then(gestureModifier),
    ) {
        if (mode == 4) { // Cine: portada difuminada + bandas negras
            Artwork(song, Modifier.fillMaxSize().blur(40.dp))
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(44.dp).background(Color.Black))
                Spacer(Modifier.weight(1f))
                Box(Modifier.fillMaxWidth().height(44.dp).background(Color.Black))
            }
        }

        Column(Modifier.fillMaxSize()) {
            if (controlsVisible) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val sourceLabel = when (lyrics) {
                        is LyricsResult.Synced -> lyrics.source.label
                        is LyricsResult.Plain -> lyrics.source.label
                        else -> LYRICS_MODES.getOrElse(mode) { "" }
                    }
                    Text(
                        "${LYRICS_MODES.getOrElse(mode) { "" }} · $sourceLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = headerColor,
                        modifier = Modifier.weight(1f),
                    )
                    if (offsetMs != 0) {
                        Text(
                            "offset ${if (offsetMs > 0) "+" else ""}$offsetMs ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (mode == 2) Color(0xFF6750A4)
                            else Color.White.copy(alpha = 0.75f),
                        )
                    }
                    TextButton(onClick = { lastUiTapAt = System.currentTimeMillis(); showSettings = true }) {
                        Text(
                            "Aa",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = if (hasTextOverride) tokens.semantic.text
                            else if (mode == 2) Color(0xFF6750A4) else Color.White,
                        )
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading || lyrics == null -> CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = if (hasTextOverride) tokens.semantic.text
                        else if (mode == 2) Color(0xFF6750A4) else Color.White,
                    )
                    lyrics is LyricsResult.Instrumental -> LyricText(
                        AnnotatedString("Canción instrumental ♪"),
                        prefs.lyricsNextSp, Color(prefs.lyricsColorCurrent), prefs,
                        Modifier.align(Alignment.Center)
                            .padding(horizontal = prefs.lyricsMarginDp.dp),
                    )
                    lyrics is LyricsResult.NotFound -> LyricText(
                        AnnotatedString(
                            "No hay letras incrustadas ni en LRCLIB para esta canción.",
                        ),
                        prefs.lyricsNextSp, Color(prefs.lyricsColorNext), prefs,
                        Modifier.align(Alignment.Center)
                            .padding(horizontal = prefs.lyricsMarginDp.dp),
                    )
                    lyrics is LyricsResult.Plain -> Column(
                        modifier = Modifier.fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(
                                horizontal = prefs.lyricsMarginDp.dp,
                                vertical = 20.dp,
                            ),
                        horizontalAlignment = lyricsBoxAlignment(prefs),
                    ) {
                        LyricText(
                            AnnotatedString(lyrics.text),
                            prefs.lyricsNextSp, Color(prefs.lyricsColorCurrent), prefs,
                            weight = (prefs.lyricsWeight - 200).coerceAtLeast(400),
                        )
                    }
                    lyrics is LyricsResult.Synced -> SyncedLyrics(
                        lines = lyrics.lines,
                        positionMs = effectiveMs,
                        prefs = prefs,
                        onLineClick = wrappedLineClick,
                    )
                }
            }

            // Karaoke clásico: offset siempre a mano, como la referencia.
            if (mode == 0 && controlsVisible) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OffsetButtons(offsetMs, wrappedOffsetChange, dark = false)
                }
            }
        }
    }

    if (showSettings) {
        LyricsSettingsSheet(
            prefs = prefs,
            offsetMs = offsetMs,
            hasWordMarks = (lyrics as? LyricsResult.Synced)
                ?.lines?.any { it.words.isNotEmpty() } == true,
            onDismiss = { showSettings = false },
            onPrefsChange = onPrefsChange,
            onOffsetChange = onOffsetChange,
            onOffsetReset = onOffsetReset,
        )
    }
}

@Composable
private fun OffsetButtons(
    offsetMs: Int,
    onOffsetChange: (Int) -> Unit,
    dark: Boolean,
) {
    val color = if (dark) LocalDesignTokens.current.semantic.accent else Color.White
    listOf(-1000 to "−1s", -100 to "−0.1s").forEach { (d, label) ->
        TextButton(onClick = {
            onOffsetChange((offsetMs + d).coerceIn(-10000, 10000))
        }) { Text(label, color = color) }
    }
    Text(
        "$offsetMs ms",
        style = MaterialTheme.typography.bodySmall,
        color = color,
    )
    listOf(100 to "+0.1s", 1000 to "+1s").forEach { (d, label) ->
        TextButton(onClick = {
            onOffsetChange((offsetMs + d).coerceIn(-10000, 10000))
        }) { Text(label, color = color) }
    }
}

@Composable
private fun SyncedLyrics(
    lines: List<LyricLine>,
    positionMs: Long,
    prefs: Prefs,
    onLineClick: (Long) -> Unit,
) {
    val mode = prefs.lyricsMode
    val currentIndex = remember(lines, positionMs) {
        lines.indexOfLast { it.timeMs <= positionMs }
    }
    val hasWordMarks = remember(lines) { lines.any { it.words.isNotEmpty() } }

    // Minimalista y cine: solo contexto inmediato, sin lista.
    if (mode == 3 || mode == 4) {
        Column(
            modifier = Modifier.fillMaxSize()
                .padding(horizontal = prefs.lyricsMarginDp.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = lyricsBoxAlignment(prefs),
        ) {
            lines.getOrNull(currentIndex - 1)?.let {
                LyricText(
                    AnnotatedString(it.text.ifBlank { "♪" }),
                    prefs.lyricsPrevSp, Color(prefs.lyricsColorPrev), prefs,
                    weight = (prefs.lyricsWeight - 200).coerceAtLeast(400),
                )
                Spacer(Modifier.height(14.dp))
            }
            lines.getOrNull(currentIndex.coerceAtLeast(0))?.let {
                LyricText(
                    wordAnnotated(it, positionMs, prefs),
                    prefs.lyricsCurrentSp, Color(prefs.lyricsColorCurrent), prefs,
                    Modifier.clickable { onLineClick(it.timeMs) },
                )
            }
            lines.getOrNull(currentIndex + 1)?.let {
                Spacer(Modifier.height(14.dp))
                LyricText(
                    AnnotatedString(it.text.ifBlank { "♪" }),
                    prefs.lyricsNextSp, Color(prefs.lyricsColorNext), prefs,
                    weight = (prefs.lyricsWeight - 200).coerceAtLeast(400),
                )
            }
        }
        return
    }

    val listState = rememberLazyListState()
    // V4 P2 letras: scroll manual pausa el auto-scroll; botón para volver
    // a sincronía y reanudación automática tras 8 s sin tocar.
    var manualScroll by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) manualScroll = true
        }
    }
    LaunchedEffect(manualScroll) {
        if (manualScroll) { delay(8_000); manualScroll = false }
    }
    LaunchedEffect(currentIndex, manualScroll) {
        if (currentIndex >= 0 && !manualScroll) {
            listState.animateScrollToItem(
                index = currentIndex,
                scrollOffset = -listState.layoutInfo.viewportSize.height / 3,
            )
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pad = (maxHeight / 3)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = prefs.lyricsMarginDp.dp,
                end = prefs.lyricsMarginDp.dp,
                top = pad,
                bottom = pad,
            ),
            verticalArrangement = Arrangement.spacedBy(
                (10 * prefs.lyricsLineSpacing).dp,
            ),
        ) {
            if (mode == 6 && !hasWordMarks) {
                item {
                    Text(
                        "Esta letra no trae marcas por palabra: se muestra por línea.",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    )
                }
            }
            itemsIndexed(lines, key = { i, _ -> i }) { index, line ->
                val isCurrent = index == currentIndex
                val size = when {
                    isCurrent -> prefs.lyricsCurrentSp
                    index < currentIndex -> prefs.lyricsPrevSp
                    else -> prefs.lyricsNextSp
                }
                val color = when {
                    isCurrent -> Color(prefs.lyricsColorCurrent)
                    index < currentIndex -> Color(prefs.lyricsColorPrev)
                    else -> Color(prefs.lyricsColorNext)
                }
                // Inmersivo: las lejanas se atenúan y desenfocan levemente.
                val distance = abs(index - currentIndex)
                val farBlur = if ((mode == 1 || mode == 5) && distance >= 3) {
                    Modifier.blur(1.dp)
                } else Modifier
                LyricText(
                    text = if (isCurrent) wordAnnotated(line, positionMs, prefs)
                    else AnnotatedString(line.text.ifBlank { "♪" }),
                    sizeSp = size,
                    color = if (distance >= 4) color.copy(alpha = color.alpha * 0.6f)
                    else color,
                    prefs = prefs,
                    weight = if (isCurrent) prefs.lyricsWeight
                    else (prefs.lyricsWeight - 200).coerceAtLeast(400),
                    modifier = Modifier.fillMaxWidth()
                        .then(farBlur)
                        .clickable { onLineClick(line.timeMs) }
                        .padding(vertical = 4.dp),
                )
            }
        }
        if (manualScroll && currentIndex >= 0) {
            TextButton(
                onClick = {
                    manualScroll = false
                    scope.launch {
                        listState.animateScrollToItem(
                            index = currentIndex,
                            scrollOffset = -listState.layoutInfo.viewportSize.height / 3,
                        )
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .background(
                        LocalDesignTokens.current.semantic.accent.copy(alpha = 0.18f),
                        RoundedCornerShape(50),
                    ),
            ) { Text("Volver a sincronía") }
        }
    }
}

// ── Ajustes de letras (Aa): todo en vivo y persistente ──────────────────────

@Composable
private fun LyricsSettingsSheet(
    prefs: Prefs,
    offsetMs: Int,
    hasWordMarks: Boolean,
    onDismiss: () -> Unit,
    onPrefsChange: (Prefs) -> Unit,
    onOffsetChange: (Int) -> Unit,
    onOffsetReset: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Letras", style = MaterialTheme.typography.titleLarge)
            Text(
                "Modo de visualización (aplica su estilo base; luego ajusta a tu gusto)",
                style = MaterialTheme.typography.titleSmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LYRICS_MODES.forEachIndexed { i, name ->
                    FilterChip(
                        selected = prefs.lyricsMode == i,
                        onClick = { onPrefsChange(prefs.withLyricsModePreset(i)) },
                        label = { Text(name) },
                    )
                }
            }
            if (prefs.lyricsMode == 6 && !hasWordMarks) {
                Text(
                    "Esta canción no trae marcas por palabra en su letra: " +
                        "se sincroniza por línea, sin fingir.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDesignTokens.current.mutedText,
                )
            }

            LyricsSlider("Tamaño línea actual: ${prefs.lyricsCurrentSp.toInt()} sp",
                prefs.lyricsCurrentSp, 16f..72f) {
                onPrefsChange(prefs.copy(lyricsCurrentSp = it))
            }
            LyricsSlider("Tamaño anteriores: ${prefs.lyricsPrevSp.toInt()} sp",
                prefs.lyricsPrevSp, 12f..48f) {
                onPrefsChange(prefs.copy(lyricsPrevSp = it))
            }
            LyricsSlider("Tamaño siguientes: ${prefs.lyricsNextSp.toInt()} sp",
                prefs.lyricsNextSp, 12f..48f) {
                onPrefsChange(prefs.copy(lyricsNextSp = it))
            }
            LyricsSlider(
                "Tamaño general (pellizco): ${(prefs.lyricsFontScale * 100).toInt()}%",
                prefs.lyricsFontScale, 0.5f..2.2f,
            ) { onPrefsChange(prefs.copy(lyricsFontScale = it)) }
            LyricsSlider("Grosor: ${prefs.lyricsWeight}",
                prefs.lyricsWeight.toFloat(), 400f..900f, steps = 4) {
                onPrefsChange(prefs.copy(lyricsWeight = (it / 100).toInt() * 100))
            }
            LyricsSlider(
                "Espaciado entre líneas: ${"%.2f".format(prefs.lyricsLineSpacing)}×",
                prefs.lyricsLineSpacing, 0.9f..1.8f,
            ) { onPrefsChange(prefs.copy(lyricsLineSpacing = it)) }
            LyricsSlider("Márgenes: ${prefs.lyricsMarginDp} dp",
                prefs.lyricsMarginDp.toFloat(), 0f..64f) {
                onPrefsChange(prefs.copy(lyricsMarginDp = it.toInt()))
            }

            Text("Alineación", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Izquierda", "Centro", "Derecha").forEachIndexed { i, name ->
                    FilterChip(
                        selected = prefs.lyricsAlign == i,
                        onClick = { onPrefsChange(prefs.copy(lyricsAlign = i)) },
                        label = { Text(name) },
                    )
                }
            }

            // Colores: elegir destino y tocar un color.
            var colorTarget by remember { mutableStateOf(0) }
            Text("Colores", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Actual", "Anterior", "Siguiente", "Resaltado")
                    .forEachIndexed { i, name ->
                        FilterChip(
                            selected = colorTarget == i,
                            onClick = { colorTarget = i },
                            label = { Text(name) },
                        )
                    }
            }
            val palette = listOf(
                0xFFFFFFFF, 0xFF1C1B1F, 0xFF00E676, 0xFFFFEB3B, 0xFFFF9800,
                0xFFFF4081, 0xFFD0BCFF, 0xFF40C4FF, 0xFF448AFF, 0xFFFF5252,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                palette.forEach { argb ->
                    val rgb = (argb and 0xFFFFFF).toInt()
                    val currentRgb = when (colorTarget) {
                        0 -> prefs.lyricsColorCurrent
                        1 -> prefs.lyricsColorPrev
                        2 -> prefs.lyricsColorNext
                        else -> prefs.lyricsColorHighlight
                    } and 0xFFFFFF
                    Box(
                        modifier = Modifier.size(36.dp).clip(CircleShape)
                            .background(Color(argb.toInt()))
                            .border(
                                width = if (rgb == currentRgb) 3.dp else 1.dp,
                                color = if (rgb == currentRgb) {
                                    LocalDesignTokens.current.semantic.accent
                                } else LocalDesignTokens.current.semantic.border,
                                shape = CircleShape,
                            )
                            .clickable {
                                // Anterior/siguiente conservan su atenuación.
                                val alpha = when (colorTarget) {
                                    1 -> 0x8C000000
                                    2 -> 0xB3000000
                                    else -> 0xFF000000
                                }
                                val value = (alpha or rgb.toLong()).toInt()
                                onPrefsChange(
                                    when (colorTarget) {
                                        0 -> prefs.copy(lyricsColorCurrent = value)
                                        1 -> prefs.copy(lyricsColorPrev = value)
                                        2 -> prefs.copy(lyricsColorNext = value)
                                        else -> prefs.copy(lyricsColorHighlight = value)
                                    },
                                )
                            },
                    )
                }
            }

            LyricsSwitch("Sombra del texto", prefs.lyricsShadow) {
                onPrefsChange(prefs.copy(lyricsShadow = it))
            }
            LyricsSwitch("Contorno del texto", prefs.lyricsOutline) {
                onPrefsChange(prefs.copy(lyricsOutline = it))
            }
            LyricsSwitch("Ocultar controles automáticamente (casi pantalla completa)",
                prefs.lyricsAutoHideControls) {
                onPrefsChange(prefs.copy(lyricsAutoHideControls = it))
            }

            Text("Gestos en las letras", style = MaterialTheme.typography.titleSmall)
            LyricsSwitch("Pellizcar para cambiar el tamaño", prefs.lyricsPinchZoom) {
                onPrefsChange(prefs.copy(lyricsPinchZoom = it))
            }
            LyricsSwitch("Deslizar para cambiar de canción", prefs.lyricsSwipeSong) {
                onPrefsChange(prefs.copy(lyricsSwipeSong = it))
            }
            LyricsSwitch("Doble toque para pausar/reproducir",
                prefs.lyricsDoubleTapPause) {
                onPrefsChange(prefs.copy(lyricsDoubleTapPause = it))
            }
            LyricsSwitch("Tocar para mostrar/ocultar controles",
                prefs.lyricsTapControls) {
                onPrefsChange(prefs.copy(lyricsTapControls = it))
            }

            Text(
                "Sincronía fina de esta canción (se guarda por canción)",
                style = MaterialTheme.typography.titleSmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OffsetButtons(offsetMs, onOffsetChange, dark = true)
            }
            LyricsSlider("Offset: $offsetMs ms", offsetMs.toFloat(),
                -5000f..5000f, steps = 99) {
                onOffsetChange(it.toInt())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onOffsetReset) {
                    Text("Volver a sincronizar (quitar offset)")
                }
                TextButton(onClick = {
                    onPrefsChange(
                        prefs.withLyricsModePreset(1).copy(lyricsFontScale = 1f),
                    )
                }) { Text("Restablecer Modo 1") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LyricsSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun LyricsSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
