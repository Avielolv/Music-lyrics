@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.autolyrics.web

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ── Etapa 3: centro de personalización Panel A ─────────────────────────────
// Categorías con buscador y vista previa. Identidad C (Glass/Neón) por
// defecto; Editorial e Hi-Fi/Estudio cambian paleta y composición, no solo
// el color. Todo persiste en Prefs y entra al perfil JSON.

val CustomCategories = listOf(
    "Studio", "Elementos UI", "Identidad", "Tema", "Fondos", "Reproductor", "Controles",
    "Tipografía", "Animaciones", "Biblioteca", "Letras", "Audio", "Perfiles",
)

private val CategoryKeywords = mapOf(
    "Studio" to "studio temas galeria midnight aurora minimal glass cyberwave amoled retro cinematic ocean custom",
    "Elementos UI" to "elementos ui accent background library icons labels dynamic corners seekbar bottombar acento fondo iconos esquinas barra",
    "Identidad" to "identidad editorial hifi estudio glass neon diseño",
    "Tema" to "tema color rgb hex primario secundario acento fondo superficie tarjeta boton texto icono barra borde degradado",
    "Fondos" to "fondo biblioteca reproductor letras imagen portada desenfoque oscurecer transparencia",
    "Reproductor" to "reproductor portada forma tamaño diseño visualizador progreso",
    "Controles" to "controles botones iconos tamaño forma separacion aleatorio repetir gestos",
    "Tipografía" to "tipografia fuente letra tamaño grosor espaciado importar",
    "Animaciones" to "animaciones velocidad intensidad reducir transiciones",
    "Biblioteca" to "biblioteca cuadricula lista columnas densidad orden tarjetas pestañas carpetas",
    "Letras" to "letras karaoke tamaño color modo sincronia",
    "Audio" to "audio ecualizador dsp efectos fidelidad avanzado",
    "Perfiles" to "perfil exportar importar json archivo restaurar licencias ffmpeg",
)

fun categoryVisible(category: String, selected: String, query: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return category == selected
    return category.lowercase().contains(q) ||
        (CategoryKeywords[category]?.contains(q) == true)
}

@Composable
fun CustomizationPreview(prefs: Prefs) {
    val tokens = LocalDesignTokens.current
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(tokens.component.cardRadius))
            .background(
                Brush.linearGradient(
                    listOf(tokens.semantic.gradientStart, tokens.semantic.gradientEnd),
                ),
            )
            .border(1.dp, tokens.semantic.border.copy(alpha = 0.5f),
                RoundedCornerShape(tokens.component.cardRadius))
            .padding(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                when (prefs.identity) {
                    0 -> "EDITORIAL"
                    1 -> "HI-FI / ESTUDIO"
                    else -> "GLASS / NEÓN"
                },
                style = MaterialTheme.typography.labelMedium,
                color = tokens.semantic.accent, fontWeight = FontWeight.Bold,
            )
            Text("Vista previa en vivo", style = MaterialTheme.typography.titleLarge,
                color = tokens.semantic.text, fontWeight = FontWeight.Bold)
            Text("Así se verá tu reproductor con estos ajustes.",
                style = MaterialTheme.typography.bodySmall, color = tokens.mutedText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(tokens.semantic.primary, tokens.semantic.accent))))
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp))
                    .background(tokens.semantic.card)) {
                    Box(Modifier.fillMaxWidth(0.45f).height(6.dp)
                        .clip(RoundedCornerShape(3.dp)).background(tokens.semantic.bar))
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

@Composable
private fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, name ->
            FilterChip(selected = selected == i, onClick = { onSelect(i) },
                label = { Text(name) })
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
                      format: (Float) -> String, onChange: (Float) -> Unit) {
    Text("$label: ${format(value)}", style = MaterialTheme.typography.bodySmall)
    Slider(value = value, onValueChange = onChange, valueRange = range)
}

/** Editor RGB + HEX de un rol de color del tema. */
@Composable
fun ColorRoleEditor(
    label: String,
    argb: Int,
    onChange: (Int) -> Unit,
    startExpanded: Boolean = false,
) {
    var expanded by remember(label) { mutableStateOf(startExpanded) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color(argb))
            .border(1.dp, LocalDesignTokens.current.semantic.border, RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text("#%06X".format(argb and 0xFFFFFF),
                style = MaterialTheme.typography.bodySmall,
                color = LocalDesignTokens.current.mutedText)
        }
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "Cerrar" else "Editar")
        }
    }
    if (expanded) {
        var r by remember(argb) { mutableStateOf(((argb shr 16) and 0xFF).toFloat()) }
        var g by remember(argb) { mutableStateOf(((argb shr 8) and 0xFF).toFloat()) }
        var b by remember(argb) { mutableStateOf((argb and 0xFF).toFloat()) }
        var a by remember(argb) { mutableStateOf(((argb ushr 24) and 0xFF).toFloat()) }
        var hex by remember(argb) { mutableStateOf("#%08X".format(argb)) }
        fun apply() {
            val v = ((a.toInt().toLong() shl 24) or (r.toInt().toLong() shl 16) or
                (g.toInt().toLong() shl 8) or b.toInt().toLong()).toInt()
            hex = "#%08X".format(v)
            onChange(v)
        }
        OutlinedTextField(value = hex, onValueChange = { input ->
            hex = input
            val clean = input.trim().removePrefix("#")
            if (clean.length == 8) clean.toLongOrNull(16)?.let { onChange(it.toInt()) }
            else if (clean.length == 6) clean.toLongOrNull(16)?.let {
                onChange((0xFF000000 or it).toInt())
            }
        }, label = { Text("HEX #AARRGGBB") }, singleLine = true,
            modifier = Modifier.width(180.dp))
        SliderRow("Rojo", r, 0f..255f, { it.toInt().toString() }) { r = it; apply() }
        SliderRow("Verde", g, 0f..255f, { it.toInt().toString() }) { g = it; apply() }
        SliderRow("Azul", b, 0f..255f, { it.toInt().toString() }) { b = it; apply() }
        SliderRow("Transparencia (alfa)", a, 0f..255f, { it.toInt().toString() }) { a = it; apply() }
        TextButton(onClick = { a = 255f; apply() }) { Text("Restablecer opacidad") }
    }
}

@Composable
fun CustomizationSections(
    prefs: Prefs,
    selected: String,
    query: String,
    onChange: (Prefs) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fontMsg by remember { mutableStateOf<String?>(null) }
    val fontPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) scope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val dest = File(context.filesDir, "custom_font.ttf")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { input.copyTo(it) }
                    } ?: error("sin datos")
                    dest.absolutePath
                }.getOrNull()
            }
            if (path != null) { onChange(prefs.copy(importedFontPath = path)); fontMsg = "Fuente importada aplicada" }
            else fontMsg = "No se pudo importar la fuente"
        }
    }

    if (categoryVisible("Studio", selected, query)) {
        SectionTitle("Studio de Diseño · temas")
        Text(
            "Cada tema aplica roles semánticos reales a toda la app. " +
                "Custom Studio conserva tus colores y abre la edición por rol en Tema.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText,
        )
        val tokens = LocalDesignTokens.current
        ReferencePreview(prefs)
        StudioThemes.forEach { studio ->
            val preview = studio.apply(prefs)
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(tokens.component.cardRadius))
                    .background(Color(preview.themeCard))
                    .border(1.dp, Color(preview.themeBorder), RoundedCornerShape(tokens.component.cardRadius))
                    .padding(tokens.primitive.spaceMd),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(studio.name, color = Color(preview.themeText),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(tokens.primitive.spaceXs)) {
                        listOf(preview.themeBackground, preview.themeCard, preview.themePrimary, preview.themeSecondary, preview.themeAccent)
                            .forEach { argb ->
                                Box(Modifier.size(tokens.primitive.iconSm).clip(CircleShape)
                                    .background(Color(argb)))
                            }
                    }
                }
                TextButton(onClick = { onChange(studio.apply(prefs)) }) { Text("Aplicar") }
            }
        }


        SectionTitle("Mis temas guardados")
        val themeStore = remember { SavedThemeStore(context) }
        var savedThemes by remember { mutableStateOf(themeStore.load()) }
        var newThemeName by remember { mutableStateOf("") }
        var themeMsg by remember { mutableStateOf<String?>(null) }
        fun persist(list: List<SavedTheme>) { savedThemes = list; themeStore.save(list) }
        var pendingExport by remember { mutableStateOf<SavedTheme?>(null) }
        val themeExporter = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            val theme = pendingExport; pendingExport = null
            if (uri != null && theme != null) scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(theme.toExportJson().toByteArray())
                        } ?: error("sin salida")
                    }.isSuccess
                }
                themeMsg = if (ok) "Tema «${theme.name}» exportado"
                    else "No se pudo exportar el tema"
            }
        }
        val themeImporter = rememberLauncherForActivityResult(
            ActivityResultContracts.GetContent(),
        ) { uri ->
            if (uri != null) scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText()
                    }.getOrNull()
                }
                val imported = text?.let { parseSavedThemeExport(it) }
                // Validación completa contra el perfil antes de guardar.
                if (imported != null && prefs.applyProfileJson(imported.profileJson) != null) {
                    persist(savedThemes.filterNot { it.name == imported.name } + imported)
                    themeMsg = "Tema «${imported.name}» importado"
                } else themeMsg = "Archivo de tema no válido"
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = newThemeName, onValueChange = { newThemeName = it },
                label = { Text("Nombre del tema") }, singleLine = true,
                modifier = Modifier.weight(1f))
            TextButton(onClick = {
                val name = newThemeName.trim()
                if (name.isBlank()) { themeMsg = "Ponle un nombre al tema" }
                else {
                    persist(savedThemes.filterNot { it.name == name } +
                        SavedTheme(name, prefs.toProfileJson()))
                    newThemeName = ""; themeMsg = "Tema «$name» guardado"
                }
            }) { Text("Guardar actual") }
        }
        savedThemes.forEach { saved ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(saved.name, modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = {
                    val applied = prefs.applyProfileJson(saved.profileJson)
                    if (applied != null) { onChange(applied); themeMsg = "Tema «${saved.name}» aplicado" }
                    else themeMsg = "Tema «${saved.name}» no válido"
                }) { Text("Aplicar") }
                TextButton(onClick = {
                    persist(savedThemes + saved.copy(name = saved.name + " copia"))
                }) { Text("Duplicar") }
                TextButton(onClick = {
                    if (newThemeName.isNotBlank()) {
                        persist(savedThemes.map {
                            if (it.name == saved.name) it.copy(name = newThemeName.trim()) else it
                        }); newThemeName = ""
                    } else themeMsg = "Escribe el nombre nuevo arriba y toca Renombrar"
                }) { Text("Renombrar") }
                TextButton(onClick = {
                    pendingExport = saved
                    themeExporter.launch(saved.name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")
                }) { Text("Exportar") }
                TextButton(onClick = { persist(savedThemes - saved) }) { Text("Eliminar") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                pendingExport = SavedTheme(
                    newThemeName.trim().ifBlank { "Tema actual" }, prefs.toProfileJson())
                themeExporter.launch("music-lyrics-tema.json")
            }) { Text("Exportar tema actual (JSON)") }
            TextButton(onClick = { themeImporter.launch("application/json") }) {
                Text("Importar tema (JSON)")
            }
        }
        SectionTitle("Herencia Global → Pantalla → Componente")
        Text(
            "El color de componente gana sobre el de pantalla, y el de " +
                "pantalla sobre el global. Restablecer quita solo ese nivel.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText,
        )
        var ovScreen by remember { mutableStateOf(0) }
        var ovComponent by remember { mutableStateOf(0) }
        var ovRole by remember { mutableStateOf(2) } // accent
        Text("Pantalla", style = MaterialTheme.typography.bodySmall)
        Chips(TOKEN_SCREENS, ovScreen) { ovScreen = it }
        Text("Componente", style = MaterialTheme.typography.bodySmall)
        Chips(TOKEN_COMPONENTS, ovComponent) { ovComponent = it }
        Text("Rol", style = MaterialTheme.typography.bodySmall)
        Chips(TOKEN_ROLES, ovRole) { ovRole = it }
        val roleName = TOKEN_ROLES[ovRole]
        val globalArgb = when (roleName) {
            "primary" -> prefs.themePrimary; "secondary" -> prefs.themeSecondary
            "accent" -> prefs.themeAccent; "background" -> prefs.themeBackground
            "surface" -> prefs.themeSurface; "card" -> prefs.themeCard
            "button" -> prefs.themeButton; "text" -> prefs.themeText
            "icon" -> prefs.themeIcon; "bar" -> prefs.themeBar
            "border" -> prefs.themeBorder; "gradientStart" -> prefs.gradientStart
            else -> prefs.gradientEnd
        }
        ColorRoleEditor(
            "Pantalla ${TOKEN_SCREENS[ovScreen]} · $roleName",
            prefs.screenOverrideArgb(TOKEN_SCREENS[ovScreen], roleName) ?: globalArgb,
        ) { onChange(prefs.withScreenOverride(TOKEN_SCREENS[ovScreen], roleName, it)) }
        ColorRoleEditor(
            "Componente ${TOKEN_COMPONENTS[ovComponent]} · $roleName",
            prefs.componentOverrideArgb(TOKEN_COMPONENTS[ovComponent], roleName)
                ?: prefs.screenOverrideArgb(TOKEN_SCREENS[ovScreen], roleName)
                ?: globalArgb,
        ) { onChange(prefs.withComponentOverride(TOKEN_COMPONENTS[ovComponent], roleName, it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                onChange(prefs.resetScreenOverrides(TOKEN_SCREENS[ovScreen]))
            }) { Text("Restablecer pantalla") }
            TextButton(onClick = {
                onChange(prefs.resetComponentOverrides(TOKEN_COMPONENTS[ovComponent]))
            }) { Text("Restablecer componente") }
        }
        TextButton(onClick = { onChange(Prefs()) }) {
            Text("Restablecer todo a valores de fábrica")
        }
        themeMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.semantic.accent) }
    }

    if (categoryVisible("Elementos UI", selected, query)) {
        SectionTitle("Elementos UI")
        Text("Cada elemento edita el ajuste real que usa la app.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText)
        var uiElement by remember { mutableStateOf(0) }
        Chips(listOf("Acento", "Fondo", "Iconos biblioteca", "Etiquetas",
            "Esquinas", "Barra progreso", "Barra inferior"), uiElement) { uiElement = it }
        when (uiElement) {
            0 -> ColorRoleEditor("Acento", prefs.themeAccent) {
                onChange(prefs.copy(themeAccent = it, useCustomTheme = true,
                    visualizerColorArgb = it, lyricsColorHighlight = it)) }
            1 -> {
                Chips(listOf("Degradado", "Sólido", "AMOLED", "Portada difuminada", "Imagen propia"),
                    prefs.backgroundStyle) { onChange(prefs.copy(backgroundStyle = it)) }
                ColorRoleEditor("Color de fondo", prefs.themeBackground) {
                    onChange(prefs.copy(themeBackground = it, useCustomTheme = true)) }
            }
            2 -> Chips(listOf("Cristal", "Plana", "Borde neón"), prefs.libraryCardStyle) {
                onChange(prefs.copy(libraryCardStyle = it)) }
            3 -> Chips(listOf("Compacta", "Normal", "Amplia"), prefs.libraryDensity) {
                onChange(prefs.copy(libraryDensity = it)) }
            4 -> Chips(listOf("Rectas", "Suaves", "Muy redondas"), prefs.cornerStyle) {
                onChange(prefs.copy(cornerStyle = it)) }
            5 -> Chips(listOf("Normal", "Color acento", "Fina"), prefs.progressStyle) {
                onChange(prefs.copy(progressStyle = it)) }
            else -> SliderRow("Transparencia barra inferior/superficies",
                prefs.surfaceAlpha, 0.4f..1f, { "${(it * 100).toInt()}%" }) {
                onChange(prefs.copy(surfaceAlpha = it)) }
        }
        ReferencePreview(prefs)
    }

    if (categoryVisible("Identidad", selected, query)) {
        SectionTitle("Identidad visual")
        Text("Cambia paleta, formas y composición. La C (Glass/Neón) es la elegida.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText)
        Chips(listOf("A · Editorial", "B · Hi-Fi/Estudio", "C · Glass/Neón"),
            prefs.identity) { onChange(prefs.copy(identity = it)) }
    }

    if (categoryVisible("Tema", selected, query)) {
        SectionTitle("Editor de tema completo")
        SwitchRow("Usar mi tema personalizado", prefs.useCustomTheme) {
            onChange(prefs.copy(useCustomTheme = it))
        }
        if (prefs.useCustomTheme) {
            ColorRoleEditor("Principal", prefs.themePrimary) { onChange(prefs.copy(themePrimary = it)) }
            ColorRoleEditor("Secundario", prefs.themeSecondary) { onChange(prefs.copy(themeSecondary = it)) }
            ColorRoleEditor("Acento", prefs.themeAccent) { onChange(prefs.copy(themeAccent = it)) }
            ColorRoleEditor("Fondo", prefs.themeBackground) { onChange(prefs.copy(themeBackground = it)) }
            ColorRoleEditor("Superficies", prefs.themeSurface) { onChange(prefs.copy(themeSurface = it)) }
            ColorRoleEditor("Tarjetas", prefs.themeCard) { onChange(prefs.copy(themeCard = it)) }
            ColorRoleEditor("Botones", prefs.themeButton) { onChange(prefs.copy(themeButton = it)) }
            ColorRoleEditor("Texto", prefs.themeText) { onChange(prefs.copy(themeText = it)) }
            ColorRoleEditor("Iconos", prefs.themeIcon) { onChange(prefs.copy(themeIcon = it)) }
            ColorRoleEditor("Barras", prefs.themeBar) { onChange(prefs.copy(themeBar = it)) }
            ColorRoleEditor("Bordes", prefs.themeBorder) { onChange(prefs.copy(themeBorder = it)) }
        }
        SectionTitle("Degradado propio")
        ColorRoleEditor("Inicio del degradado", prefs.gradientStart) {
            onChange(prefs.copy(gradientStart = it))
        }
        ColorRoleEditor("Fin del degradado", prefs.gradientEnd) {
            onChange(prefs.copy(gradientEnd = it))
        }
    }

    if (categoryVisible("Fondos", selected, query)) {
        var bgTab by remember { mutableStateOf(2) }
        Chips(listOf("Imágenes", "Colores", "Gradientes"), bgTab) { bgTab = it }
        when (bgTab) {
            0 -> {
                Text("Imagen propia a pantalla completa (se elige en el reproductor, " +
                    "fondo «Imagen propia») o portada difuminada.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalDesignTokens.current.mutedText)
                Chips(listOf("Portada difuminada", "Imagen propia"),
                    if (prefs.backgroundStyle == 4) 1 else 0) {
                    onChange(prefs.copy(backgroundStyle = if (it == 1) 4 else 3)) }
            }
            1 -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0xFF0D0F16, 0xFF160A2E, 0xFF04222E, 0xFF0C1714, 0xFF000000)
                    .forEach { argb ->
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                            .background(Color(argb.toInt()))
                            .border(1.dp, LocalDesignTokens.current.semantic.border,
                                RoundedCornerShape(10.dp))
                            .clickableNoRipple {
                                onChange(prefs.copy(themeBackground = argb.toInt(),
                                    backgroundStyle = 1, useCustomTheme = true))
                            })
                    }
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    0xFF2A1030 to 0xFF0D0F16, 0xFF4A0E6E to 0xFF2E0A3E,
                    0xFF075A73 to 0xFF03202B, 0xFF123B2E to 0xFF0C1714,
                    0xFF3E0A0A to 0xFF160505,
                ).forEach { (a, b) ->
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                        .background(Brush.linearGradient(
                            listOf(Color(a.toInt()), Color(b.toInt()))))
                        .clickableNoRipple {
                            onChange(prefs.copy(gradientStart = a.toInt(),
                                gradientEnd = b.toInt(), backgroundStyle = 0,
                                bgLibraryStyle = 2, bgLyricsStyle = 2))
                        })
                }
            }
        }
        SectionTitle("Fondo de la biblioteca")
        Chips(listOf("Identidad", "Sólido", "Degradado propio", "AMOLED"),
            prefs.bgLibraryStyle) { onChange(prefs.copy(bgLibraryStyle = it)) }
        SectionTitle("Fondo de las letras")
        Chips(listOf("Identidad", "Sólido", "Degradado propio", "AMOLED"),
            prefs.bgLyricsStyle) { onChange(prefs.copy(bgLyricsStyle = it)) }
        SliderRow("Oscurecimiento sobre imagen/portada", prefs.bgDarken, 0f..0.9f,
            { "${(it * 100).toInt()}%" }) { onChange(prefs.copy(bgDarken = it)) }
        SliderRow("Desenfoque de portada de fondo", prefs.bgBlurDp.toFloat(), 0f..80f,
            { "${it.toInt()} dp" }) { onChange(prefs.copy(bgBlurDp = it.toInt())) }
    }

    if (categoryVisible("Reproductor", selected, query)) {
        SectionTitle("Forma de la portada")
        Chips(listOf("Redondeada", "Círculo", "Cuadrada", "Muy redonda"),
            prefs.coverShape) {
            onChange(prefs.copy(coverShape = it, roundCover = it == 1))
        }
        SliderRow("Tamaño de la portada", prefs.coverScale, 0.6f..1f,
            { "${(it * 100).toInt()}%" }) { onChange(prefs.copy(coverScale = it)) }
        SectionTitle("Barra de progreso")
        Chips(listOf("Normal", "Color acento", "Fina"), prefs.progressStyle) {
            onChange(prefs.copy(progressStyle = it))
        }
        SwitchRow("Mostrar visualizador en el reproductor", prefs.visualizerEnabled) {
            onChange(prefs.copy(visualizerEnabled = it))
        }
        PlayerDesignGallerySection(
            selected = PlayerDesign.fromId(prefs.playerDesignId),
            prefs = prefs,
            onSelect = { onChange(prefs.copy(playerDesignId = it.id)) },
        )
        SectionTitle("Visualizador (datos reales de audio)")
        VisualizerStylePicker(
            selected = VisualizerStyle.fromOrdinalOrDefault(prefs.visualizerStyle),
            onSelect = { onChange(prefs.copy(visualizerStyle = it.ordinal, visualizerEnabled = true)) },
        )
        SliderRow("Sensibilidad", prefs.visualizerSensitivity, 0.2f..3f,
            { "%.1fx".format(it) }) { onChange(prefs.copy(visualizerSensitivity = it)) }
        SliderRow("Barras", prefs.visualizerBarCount.toFloat(), 4f..64f,
            { it.toInt().toString() }) { onChange(prefs.copy(visualizerBarCount = it.toInt())) }
        SliderRow("Alto", prefs.visualizerHeightDp.toFloat(), 24f..240f,
            { "${it.toInt()} dp" }) { onChange(prefs.copy(visualizerHeightDp = it.toInt())) }
        SliderRow("Transparencia", prefs.visualizerAlpha, 0f..1f,
            { "${(it * 100).toInt()}%" }) { onChange(prefs.copy(visualizerAlpha = it)) }
        SliderRow("Intensidad", prefs.visualizerIntensity, 0f..2f,
            { "%.1f".format(it) }) { onChange(prefs.copy(visualizerIntensity = it)) }
        SliderRow("Velocidad de caída", prefs.visualizerFallSpeed, 0f..1f,
            { "%.2f".format(it) }) { onChange(prefs.copy(visualizerFallSpeed = it)) }
        SwitchRow("Color del tema", prefs.visualizerUseThemeColor) {
            onChange(prefs.copy(visualizerUseThemeColor = it))
        }
        if (!prefs.visualizerUseThemeColor) {
            ColorRoleEditor("Color del visualizador", prefs.visualizerColorArgb) {
                onChange(prefs.copy(visualizerColorArgb = it))
            }
        }
        SwitchRow("Tapas de pico", prefs.visualizerShowPeakCaps) {
            onChange(prefs.copy(visualizerShowPeakCaps = it))
        }
    }

    if (categoryVisible("Controles", selected, query)) {
        SliderRow("Separación entre controles", prefs.controlSpacing.toFloat(), 0f..32f,
            { "${it.toInt()} dp" }) { onChange(prefs.copy(controlSpacing = it.toInt())) }
        SwitchRow("Mostrar aleatorio y repetir", prefs.showShuffleRepeat) {
            onChange(prefs.copy(showShuffleRepeat = it))
        }
    }

    if (categoryVisible("Tipografía", selected, query)) {
        SliderRow("Tamaño general del texto", prefs.fontScaleGlobal, 0.8f..1.4f,
            { "${(it * 100).toInt()}%" }) { onChange(prefs.copy(fontScaleGlobal = it)) }
        SliderRow("Grosor general", prefs.fontWeightGlobal.toFloat(), 300f..800f,
            { it.toInt().toString() }) { onChange(prefs.copy(fontWeightGlobal = it.toInt())) }
        SliderRow("Espaciado entre letras", prefs.letterSpacingEm, -0.02f..0.12f,
            { "%.2f em".format(it) }) { onChange(prefs.copy(letterSpacingEm = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { fontPicker.launch("*/*") }) {
                Text("Importar fuente (.ttf/.otf)")
            }
            if (prefs.importedFontPath.isNotBlank()) {
                TextButton(onClick = { onChange(prefs.copy(importedFontPath = "")) }) {
                    Text("Quitar fuente importada")
                }
            }
        }
        fontMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.semantic.accent) }
    }

    if (categoryVisible("Animaciones", selected, query)) {
        SliderRow("Velocidad de animaciones", prefs.animationSpeed, 0.25f..2.5f,
            { "%.2fx".format(it) }) { onChange(prefs.copy(animationSpeed = it)) }
        SliderRow("Intensidad de animaciones", prefs.animationIntensity, 0f..1.5f,
            { "${(it * 100).toInt()}%" }) { onChange(prefs.copy(animationIntensity = it)) }
        Text("Reducir o desactivar: chips de Animaciones abajo en esta categoría.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalDesignTokens.current.mutedText)
    }

    if (categoryVisible("Biblioteca", selected, query)) {
        SectionTitle("Biblioteca A · cuadrícula viva")
        SectionTitle("Columnas")
        Chips(listOf("Adaptativo", "2", "3", "4"),
            when (prefs.libraryColumns) { 2 -> 1; 3 -> 2; 4 -> 3; else -> 0 }) {
            onChange(prefs.copy(libraryColumns = listOf(0, 2, 3, 4)[it], libraryGrid = true))
        }
        SectionTitle("Densidad")
        Chips(listOf("Compacta", "Normal", "Amplia"), prefs.libraryDensity) {
            onChange(prefs.copy(libraryDensity = it))
        }
        SectionTitle("Ordenar canciones por")
        Chips(listOf("Título", "Artista", "Álbum", "Duración"), prefs.librarySort) {
            onChange(prefs.copy(librarySort = it))
        }
        SectionTitle("Estilo de tarjeta")
        Chips(listOf("Cristal", "Plana", "Borde neón"), prefs.libraryCardStyle) {
            onChange(prefs.copy(libraryCardStyle = it))
        }
        SectionTitle("Pestañas visibles")
        SwitchRow("Carpetas", prefs.showTabFolders) { onChange(prefs.copy(showTabFolders = it)) }
        SwitchRow("Álbumes", prefs.showTabAlbums) { onChange(prefs.copy(showTabAlbums = it)) }
        SwitchRow("Artistas", prefs.showTabArtists) { onChange(prefs.copy(showTabArtists = it)) }
    }
    if (categoryVisible("Perfiles", selected, query)) {
        SectionTitle("Perfiles y respaldos por sección")
        SectionProfileManager(
            currentPrefs = prefs,
            onApply = onChange,
            currentExtras = SectionExtras(
                playerDesignId = prefs.playerDesignId,
                visualizerStyle = prefs.visualizerStyle,
                visualizerSensitivity = prefs.visualizerSensitivity,
                visualizerBarCount = prefs.visualizerBarCount,
                visualizerHeightDp = prefs.visualizerHeightDp,
                visualizerSizeScale = prefs.visualizerSizeScale,
                visualizerAlpha = prefs.visualizerAlpha,
                visualizerIntensity = prefs.visualizerIntensity,
                visualizerFallSpeed = prefs.visualizerFallSpeed,
                visualizerSmoothing = prefs.visualizerSmoothing,
                visualizerAccentArgb = prefs.visualizerColorArgb,
                visualizerShowPeakCaps = prefs.visualizerShowPeakCaps,
            ),
        )
    }
}

/** Click sin ripple para muestras de color/gradiente. */
@Composable
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember {
            androidx.compose.foundation.interaction.MutableInteractionSource() },
        indication = null, onClick = onClick)

/**
 * Preview fiel a la dirección visual de referencia: biblioteca con iconos
 * circulares en acento, portada circular glass, controles circulares con
 * anillo de acento, seekbar fina con degradado y mini EQ de barras/knobs.
 * Todo sale de los tokens/Prefs reales: lo que se ve es lo que aplica.
 */
@Composable
private fun ReferencePreview(prefs: Prefs) {
    val t = designTokensFrom(prefs)
    val accent = t.semantic.accent
    val grad = Brush.horizontalGradient(
        listOf(t.semantic.gradientStart, accent, t.semantic.primary))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(t.component.cardRadius))
            .background(Brush.verticalGradient(
                listOf(t.semantic.gradientStart, t.semantic.background)))
            .border(1.dp, t.semantic.border, RoundedCornerShape(t.component.cardRadius))
            .padding(t.primitive.spaceMd),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Biblioteca", color = t.semantic.text, fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleSmall)
        listOf("Todas las canciones", "Carpetas", "Álbumes", "Artistas").forEach { label ->
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(28.dp).clip(CircleShape)
                    .border(1.dp, accent, CircleShape)
                    .background(t.semantic.card.copy(alpha = t.surfaceAlpha)),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                }
                Text(label, color = t.semantic.text,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(72.dp).clip(CircleShape)
                .background(Brush.radialGradient(
                    listOf(t.semantic.card, t.semantic.background)))
                .border(1.dp, accent.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center) {
                Text("▶", color = t.semantic.text,
                    style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f)) {
                Text("Canción de ejemplo", color = t.semantic.text,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium)
                Text("Artista", color = t.semantic.text.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall)
                Text("${prefs.playbackSpeed}x", color = accent,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            listOf("⏮", "▶", "⏭").forEachIndexed { i, glyph ->
                val size = if (i == 1) t.component.controlSize else 44.dp
                Box(Modifier.size(size).clip(CircleShape)
                    .border(if (i == 1) 2.dp else 1.dp, accent, CircleShape)
                    .background(t.semantic.card.copy(alpha = t.surfaceAlpha)),
                    contentAlignment = Alignment.Center) {
                    Text(glyph, color = t.semantic.text)
                }
                Spacer(Modifier.width(14.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(t.component.progressHeight)
            .clip(RoundedCornerShape(50)).background(t.semantic.bar.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxWidth(0.45f).height(t.component.progressHeight)
                .clip(RoundedCornerShape(50)).background(grad))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom) {
            listOf(0.4f, 0.7f, 0.55f, 0.9f, 0.65f, 0.8f, 0.5f, 0.75f, 0.6f, 0.45f)
                .forEach { h ->
                    Box(Modifier.width(10.dp).height((36 * h).dp)
                        .clip(RoundedCornerShape(5.dp)).background(grad))
                }
            listOf("Bass", "Treble").forEach { label ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(40.dp).clip(CircleShape)
                        .border(1.dp, accent, CircleShape)
                        .background(t.semantic.card), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
                    }
                    Text(label, color = t.semantic.text.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
