package com.autolyrics.web

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray

/**
 * V4 Bloque 2 — Editor por bloques del reproductor (referencia 9:
 * botones «+» grises, selectores de color circulares arcoíris junto a
 * título/artista y velocidad visible).
 *
 * La composición es una lista ordenada de bloques reales persistida en
 * `Prefs.playerBlocksJson` (JSON array de ids). El reproductor real la
 * respeta fuera del modo edición; el editor añade/quita/reordena con
 * las operaciones puras de este archivo (probadas en V4CoreTest).
 */
enum class PlayerBlock(val id: String, val label: String) {
    COVER("cover", "Portada"),
    TITLE("title", "Título"),
    ARTIST("artist", "Artista"),
    LYRICS("lyrics", "Letras"),
    VISUALIZER("visualizer", "Visualizador"),
    INFO("info", "Info audio y velocidad"),
    SEEKBAR("seekbar", "Barra de progreso"),
    CONTROLS("controls", "Controles"),
    SECONDARY("secondary", "Botones secundarios"),
    ;

    companion object {
        fun fromId(id: String): PlayerBlock? = entries.firstOrNull { it.id == id }
    }
}

/** Composición por defecto: la del reproductor previo al Bloque 2. */
val DEFAULT_PLAYER_BLOCKS: List<PlayerBlock> = listOf(
    PlayerBlock.COVER,
    PlayerBlock.TITLE,
    PlayerBlock.ARTIST,
    PlayerBlock.INFO,
    PlayerBlock.VISUALIZER,
    PlayerBlock.SEEKBAR,
    PlayerBlock.CONTROLS,
    PlayerBlock.SECONDARY,
)

/** Debe coincidir con serializePlayerBlocks(DEFAULT_PLAYER_BLOCKS). */
const val DEFAULT_PLAYER_BLOCKS_JSON =
    "[\"cover\",\"title\",\"artist\",\"info\",\"visualizer\",\"seekbar\",\"controls\",\"secondary\"]"

fun serializePlayerBlocks(blocks: List<PlayerBlock>): String =
    JSONArray(blocks.distinct().map { it.id }).toString()

/**
 * Parsea la composición guardada. Devuelve null si el JSON no es un
 * array válido (el llamador decide el fallback); ids desconocidos se
 * ignoran y los duplicados se deduplican conservando el orden. Un
 * array vacío es una composición válida (sin bloques).
 */
fun parsePlayerBlocks(raw: String): List<PlayerBlock>? = runCatching {
    val arr = JSONArray(raw.trim())
    (0 until arr.length())
        .mapNotNull { PlayerBlock.fromId(arr.optString(it)) }
        .distinct()
}.getOrNull()

/** JSON canónico de una composición importada, o null si no es válida. */
fun canonicalPlayerBlocksJson(raw: String): String? =
    parsePlayerBlocks(raw)?.let { serializePlayerBlocks(it) }

/** Bloques de la composición actual; JSON inválido cae al diseño por defecto. */
fun Prefs.playerBlocks(): List<PlayerBlock> =
    parsePlayerBlocks(playerBlocksJson) ?: DEFAULT_PLAYER_BLOCKS

fun Prefs.withPlayerBlocks(blocks: List<PlayerBlock>): Prefs =
    copy(playerBlocksJson = serializePlayerBlocks(blocks))

/** Inserta [block] en [index] (recortado); si ya está, no cambia nada. */
fun addPlayerBlock(
    blocks: List<PlayerBlock>,
    block: PlayerBlock,
    index: Int = blocks.size,
): List<PlayerBlock> {
    if (block in blocks) return blocks
    return blocks.toMutableList().apply { add(index.coerceIn(0, size), block) }
}

fun removePlayerBlock(blocks: List<PlayerBlock>, block: PlayerBlock): List<PlayerBlock> =
    blocks - block

/** Mueve [block] [delta] posiciones (-1 sube, +1 baja), con tope en los extremos. */
fun movePlayerBlock(
    blocks: List<PlayerBlock>,
    block: PlayerBlock,
    delta: Int,
): List<PlayerBlock> {
    val from = blocks.indexOf(block)
    if (from < 0) return blocks
    val to = (from + delta).coerceIn(0, blocks.lastIndex)
    if (to == from) return blocks
    return blocks.toMutableList().apply { add(to, removeAt(from)) }
}

/** Bloques que aún se pueden añadir con el botón «+». */
fun availablePlayerBlocks(blocks: List<PlayerBlock>): List<PlayerBlock> =
    PlayerBlock.entries.filter { it !in blocks }

// ── Cromo del editor (solo modo edición) ─────────────────────────────────────

/** Botón «+» gris redondeado de la referencia: inserta un bloque aquí. */
@Composable
fun AddBlockButton(onClick: () -> Unit) {
    val tokens = LocalDesignTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(tokens.semantic.card.copy(alpha = 0.85f))
                .border(1.dp, tokens.semantic.border, RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .semantics { contentDescription = "Añadir bloque aquí" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Add,
                contentDescription = null,
                tint = tokens.semantic.text,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

/** Cabecera de un bloque en modo edición: nombre, subir, bajar y quitar. */
@Composable
fun BlockEditHeader(
    block: PlayerBlock,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val tokens = LocalDesignTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            block.label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = tokens.semantic.accent,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Subir ${block.label}")
        }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Bajar ${block.label}")
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Close, contentDescription = "Quitar ${block.label}")
        }
    }
}

/** Diálogo del «+»: elige qué bloque real insertar en esa posición. */
@Composable
fun AddBlockDialog(
    available: List<PlayerBlock>,
    onPick: (PlayerBlock) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Añadir bloque") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (available.isEmpty()) {
                    Text(
                        "Ya están todos los bloques en el reproductor. " +
                            "Quita uno con su × para poder añadirlo en otro sitio.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                available.forEach { block ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPick(block) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text(block.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

/**
 * Selector de color circular arcoíris de la referencia, junto a
 * título/artista en modo edición. El centro muestra el color actual.
 */
@Composable
fun RainbowColorDot(
    currentArgb: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val rainbow = listOf(
        Color(0xFFFF1744), Color(0xFFFF9100), Color(0xFFFFEA00),
        Color(0xFF00E676), Color(0xFF00B0FF), Color(0xFF7C4DFF),
        Color(0xFFFF1744),
    )
    Box(
        modifier = Modifier.size(36.dp)
            .clip(CircleShape)
            .background(Brush.sweepGradient(rainbow))
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .background(Color(currentArgb))
                .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
        )
    }
}

/**
 * Editor de color de título/artista: reutiliza el editor RGB/HEX/
 * transparencia del Studio (ColorRoleEditor) con preview del texto en
 * el color elegido; cada cambio aplica al instante vía [onChange].
 */
@Composable
fun PlayerTextColorDialog(
    label: String,
    sampleText: String,
    argb: Int,
    hasOverride: Boolean,
    onChange: (Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Color de $label") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    sampleText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(argb),
                    maxLines = 1,
                )
                ColorRoleEditor(label, argb, onChange, startExpanded = true)
                if (hasOverride) {
                    TextButton(onClick = onReset) {
                        Text("Restablecer color heredado")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } },
    )
}
