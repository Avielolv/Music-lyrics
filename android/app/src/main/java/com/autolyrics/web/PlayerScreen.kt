@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.autolyrics.web

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lyrics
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
) {
    var showLyrics by remember { mutableStateOf(false) }
    var lyrics by remember(song.id) { mutableStateOf<LyricsResult?>(null) }
    var loadingLyrics by remember(song.id) { mutableStateOf(false) }

    LaunchedEffect(song.id, showLyrics) {
        if (showLyrics && lyrics == null && !loadingLyrics) {
            loadingLyrics = true
            lyrics = fetchLyrics(song)
            loadingLyrics = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reproduciendo", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // La portada y las letras ocupan el mismo lugar: al mostrar las
            // letras, la portada se oculta temporalmente.
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                if (showLyrics) {
                    LyricsView(
                        lyrics = lyrics,
                        loading = loadingLyrics,
                        positionMs = positionMs,
                        fontScale = prefs.lyricsFontScale,
                        onLineClick = { onSeek(it) },
                    )
                } else {
                    Artwork(
                        song,
                        Modifier.fillMaxWidth(0.92f).aspectRatio(1f),
                        round = prefs.roundCover,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                song.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                "${song.artist} · ${song.album}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(8.dp))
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
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDuration(positionMs), style = MaterialTheme.typography.bodySmall)
                Text(formatDuration(durationMs), style = MaterialTheme.typography.bodySmall)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Filled.Shuffle,
                        contentDescription = "Aleatorio",
                        tint = if (shuffle) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onPrevious, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "Anterior",
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = onPlayPause, modifier = Modifier.size(72.dp)) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "Siguiente",
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = onCycleRepeat) {
                    Icon(
                        if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne
                        else Icons.Filled.Repeat,
                        contentDescription = "Repetir",
                        tint = if (repeatMode != Player.REPEAT_MODE_OFF) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            FilterChip(
                selected = showLyrics,
                onClick = { showLyrics = !showLyrics },
                label = { Text(if (showLyrics) "Ver portada" else "Ver letras") },
                leadingIcon = {
                    Icon(Icons.Filled.Lyrics, contentDescription = null, modifier = Modifier.size(18.dp))
                },
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LyricsView(
    lyrics: LyricsResult?,
    loading: Boolean,
    positionMs: Long,
    fontScale: Float,
    onLineClick: (Long) -> Unit,
) {
    when {
        loading || lyrics == null -> CircularProgressIndicator()
        lyrics is LyricsResult.Instrumental ->
            Text("Canción instrumental 🎵", textAlign = TextAlign.Center)
        lyrics is LyricsResult.NotFound -> Text(
            "No se encontraron letras en LRCLIB para esta canción.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        lyrics is LyricsResult.Plain -> Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(vertical = 16.dp),
        ) {
            Text(
                lyrics.text,
                fontSize = (18 * fontScale).sp,
                lineHeight = (28 * fontScale).sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        lyrics is LyricsResult.Synced -> {
            val lines = lyrics.lines
            val currentIndex = remember(lines, positionMs) {
                lines.indexOfLast { it.timeMs <= positionMs }
            }
            val listState = rememberLazyListState()
            LaunchedEffect(currentIndex) {
                if (currentIndex >= 0) {
                    listState.animateScrollToItem(
                        index = currentIndex,
                        scrollOffset = -listState.layoutInfo.viewportSize.height / 3,
                    )
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(lines) { index, line ->
                    val isCurrent = index == currentIndex
                    Text(
                        text = line.text.ifBlank { "♪" },
                        fontSize = ((if (isCurrent) 22 else 18) * fontScale).sp,
                        lineHeight = ((if (isCurrent) 30 else 26) * fontScale).sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onLineClick(line.timeMs) }
                            .padding(vertical = 6.dp, horizontal = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsDialog(
    prefs: Prefs,
    onDismiss: () -> Unit,
    onChange: (Prefs) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Personalización") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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

                Text(
                    "Tamaño de la letra de las letras: ${(prefs.lyricsFontScale * 100).toInt()}%",
                    style = MaterialTheme.typography.titleSmall,
                )
                Slider(
                    value = prefs.lyricsFontScale,
                    onValueChange = { onChange(prefs.copy(lyricsFontScale = it)) },
                    valueRange = 0.7f..1.6f,
                )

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
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = prefs.shortFolders,
                        onCheckedChange = { onChange(prefs.copy(shortFolders = it)) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
    )
}
