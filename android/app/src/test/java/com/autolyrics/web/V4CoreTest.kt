package com.autolyrics.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.graphics.toArgb

class V4CoreTest {
    @Test fun studioThemesAreTenAndApply() {
        assertEquals(10, StudioThemes.size)
        val base = Prefs()
        StudioThemes.forEach { theme ->
            val applied = theme.apply(base)
            assertTrue(theme.name, applied.useCustomTheme)
        }
        assertEquals("Midnight Hi-Fi", StudioThemes.first().name)
        assertEquals("Custom Studio", StudioThemes.last().name)
    }

    @Test fun tokensDeriveFromPrefs() {
        val tokens = designTokensFrom(Prefs(controlSize = 2, cornerStyle = 2))
        assertEquals(72f, tokens.component.controlSize.value, 0.01f)
        assertEquals(28f, tokens.component.cardRadius.value, 0.01f)
    }

    @Test fun profileRoundTripKeepsAllFields() {
        val src = Prefs(
            eqEnabled = true, eqPreset = "Rock", eqBandsMb = listOf(100, -200, 300),
            dspEnabled = true, dspPreampMb = -600, dspWidth = 140,
            crossfadeSec = 6, replayGainMode = 2, playbackSpeed = 1.5f,
            visualizerEnabled = false, visualizerColorArgb = 0x80112233.toInt(),
            customColorArgb = 0x7F6750A4, excludedFolders = setOf("WhatsApp"),
            onlySelectedFolders = true, includedFolders = setOf("Music"),
            lyricsOffsetMs = -250, resumeEnabled = false,
            playerBlocksJson = serializePlayerBlocks(
                listOf(PlayerBlock.TITLE, PlayerBlock.COVER, PlayerBlock.LYRICS,
                    PlayerBlock.CONTROLS),
            ),
        )
        val back = Prefs().applyProfileJson(src.toProfileJson())!!
        assertEquals(src.eqBandsMb, back.eqBandsMb)
        assertEquals(src.dspWidth, back.dspWidth)
        assertEquals(6, back.crossfadeSec)
        assertEquals(1.5f, back.playbackSpeed, 0.001f)
        assertEquals(0x80112233.toInt(), back.visualizerColorArgb)
        assertEquals(0x7F6750A4, back.customColorArgb)
        assertEquals(setOf("WhatsApp"), back.excludedFolders)
        assertEquals(setOf("Music"), back.includedFolders)
        assertEquals(-250, back.lyricsOffsetMs)
        assertTrue(!back.visualizerEnabled && !back.resumeEnabled)
        assertEquals(src.playerBlocksJson, back.playerBlocksJson)
        assertEquals(
            listOf(PlayerBlock.TITLE, PlayerBlock.COVER, PlayerBlock.LYRICS,
                PlayerBlock.CONTROLS),
            back.playerBlocks(),
        )
    }

    @Test fun oldProfileDoesNotOverwriteMissingFields() {
        val cur = Prefs(crossfadeSec = 9, dspEnabled = true)
        val back = cur.applyProfileJson(
            "{\"app\":\"Music-lyrics\",\"version\":3,\"themeMode\":\"DARK\"}"
        )!!
        assertEquals(9, back.crossfadeSec)
        assertTrue(back.dspEnabled)
        assertEquals(ThemeMode.DARK, back.themeMode)
    }

    @Test fun visualizerSectionRoundTrip() {
        val src = Prefs(visualizerStyle = 5, visualizerBarCount = 40,
            visualizerUseThemeColor = false, visualizerColorArgb = 0xFF112233.toInt(),
            visualizerShowPeakCaps = false)
        val json = SectionProfileCodec.captureValues(ProfileSection.VISUALIZER, src)
        val back = SectionProfileCodec.applyValues(ProfileSection.VISUALIZER, json, Prefs()).prefs
        assertEquals(5, back.visualizerStyle)
        assertEquals(40, back.visualizerBarCount)
        assertEquals(0xFF112233.toInt(), back.visualizerColorArgb)
        assertTrue(!back.visualizerUseThemeColor && !back.visualizerShowPeakCaps)
    }

    @Test fun tokenInheritanceComponentWinsOverScreenOverGlobal() {
        val base = Prefs(themeAccent = 0xFF000001.toInt())
        val screened = base.withScreenOverride("Biblioteca", "accent", 0xFF000002.toInt())
        val comp = screened.withComponentOverride("MiniPlayer", "accent", 0xFF000003.toInt())
        assertEquals(0xFF000001.toInt(),
            designTokensFrom(comp).semantic.accent.toArgb())
        assertEquals(0xFF000002.toInt(),
            designTokensFrom(comp, screen = "Biblioteca").semantic.accent.toArgb())
        assertEquals(0xFF000003.toInt(),
            designTokensFrom(comp, "Biblioteca", "MiniPlayer").semantic.accent.toArgb())
        val reset = comp.resetComponentOverrides("MiniPlayer")
        assertEquals(0xFF000002.toInt(),
            designTokensFrom(reset, "Biblioteca", "MiniPlayer").semantic.accent.toArgb())
        // Overrides viajan en el perfil global sin pérdida.
        val back = Prefs().applyProfileJson(comp.toProfileJson())!!
        assertEquals(comp.screenOverridesJson, back.screenOverridesJson)
        assertEquals(comp.componentOverridesJson, back.componentOverridesJson)
    }

    @Test fun savedThemeExportImportValidated() {
        val theme = SavedTheme("Mi tema", Prefs(crossfadeSec = 5).toProfileJson())
        val back = parseSavedThemeExport(theme.toExportJson())!!
        assertEquals("Mi tema", back.name)
        assertEquals(5, Prefs().applyProfileJson(back.profileJson)!!.crossfadeSec)
        assertEquals(null, parseSavedThemeExport("{\"app\":\"Otra\"}"))
        assertEquals(null, parseSavedThemeExport("no json"))
    }

    @Test fun crossfadeWindowScalesWithSpeed() {
        fun windowMs(sec: Int, speed: Float) =
            (sec * 1000L * speed.coerceIn(0.5f, 2.0f)).toLong()
        assertEquals(6000L, windowMs(6, 1f))
        assertEquals(12000L, windowMs(6, 2f))
        assertEquals(3000L, windowMs(6, 0.5f))
    }

    @Test fun screenOverridesAreIsolatedPerScreen() {
        // Bloque 1: el override de Reproductor no tiñe Biblioteca,
        // Letras ni Ajustes; cada pantalla resuelve el suyo.
        var prefs = Prefs(themeAccent = 0xFF000001.toInt(), themeText = 0xFF000010.toInt())
        prefs = prefs.withScreenOverride(TokenScreen.REPRODUCTOR, "accent", 0xFF000002.toInt())
        prefs = prefs.withScreenOverride(TokenScreen.LETRAS, "text", 0xFF000020.toInt())
        assertEquals(0xFF000002.toInt(),
            designTokensFrom(prefs, TokenScreen.REPRODUCTOR).semantic.accent.toArgb())
        assertEquals(0xFF000001.toInt(),
            designTokensFrom(prefs, TokenScreen.BIBLIOTECA).semantic.accent.toArgb())
        assertEquals(0xFF000001.toInt(),
            designTokensFrom(prefs, TokenScreen.AJUSTES).semantic.accent.toArgb())
        assertEquals(0xFF000020.toInt(),
            designTokensFrom(prefs, TokenScreen.LETRAS).semantic.text.toArgb())
        assertEquals(0xFF000010.toInt(),
            designTokensFrom(prefs, TokenScreen.REPRODUCTOR).semantic.text.toArgb())
        // Reset de pantalla vuelve al global sin tocar las demás.
        val reset = prefs.resetScreenOverrides(TokenScreen.REPRODUCTOR)
        assertEquals(0xFF000001.toInt(),
            designTokensFrom(reset, TokenScreen.REPRODUCTOR).semantic.accent.toArgb())
        assertEquals(0xFF000020.toInt(),
            designTokensFrom(reset, TokenScreen.LETRAS).semantic.text.toArgb())
    }

    @Test fun componentOverridesWinOnEveryScreen() {
        // Controles/Barras/Tarjetas/Botones/MiniPlayer ganan a su pantalla.
        val cases = listOf(
            TokenScreen.REPRODUCTOR to TokenComponent.CONTROLES,
            TokenScreen.REPRODUCTOR to TokenComponent.BARRAS,
            TokenScreen.BIBLIOTECA to TokenComponent.TARJETAS,
            TokenScreen.BIBLIOTECA to TokenComponent.MINI_PLAYER,
            TokenScreen.AJUSTES to TokenComponent.BOTONES,
        )
        cases.forEach { (screen, component) ->
            var prefs = Prefs(themeAccent = 0xFF000001.toInt())
            prefs = prefs.withScreenOverride(screen, "accent", 0xFF000002.toInt())
            prefs = prefs.withComponentOverride(component, "accent", 0xFF000003.toInt())
            assertEquals("$screen/$component", 0xFF000003.toInt(),
                designTokensFrom(prefs, screen, component).semantic.accent.toArgb())
            assertEquals("$screen sin componente", 0xFF000002.toInt(),
                designTokensFrom(prefs, screen).semantic.accent.toArgb())
        }
    }

    @Test fun resolveRoleAndReadableOn() {
        assertEquals(1, resolveRoleArgb(1, null, null))
        assertEquals(2, resolveRoleArgb(1, 2, null))
        assertEquals(3, resolveRoleArgb(1, 2, 3))
        assertEquals(0xFF000000.toInt(), readableOnArgb(0xFFFFFFFF.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), readableOnArgb(0xFF000000.toInt()))
        // Lima de la referencia (Midnight Hi-Fi): texto negro legible.
        assertEquals(0xFF000000.toInt(), readableOnArgb(0xFFD4F542.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), readableOnArgb(0xFF120826.toInt()))
    }

    @Test fun derivedComponentTokens() {
        val tokens = designTokensFrom(
            Prefs(controlSize = 2, progressStyle = 2, surfaceAlpha = 0.8f,
                themePrimary = 0xFFD4F542.toInt(), themeText = 0xFFF2F5F7.toInt(),
                themeCard = 0xFF1C2026.toInt(), themeAccent = 0xFFD4F542.toInt()),
            TokenScreen.REPRODUCTOR, TokenComponent.CONTROLES,
        )
        assertEquals(92f, tokens.component.playControlSize.value, 0.01f)
        assertEquals(52f, tokens.component.iconCircleSize.value, 0.01f)
        assertEquals(3f, tokens.component.progressHeight.value, 0.01f)
        assertEquals(0.62f, tokens.mutedText.alpha, 0.01f)
        assertEquals(0.8f, tokens.glassCard.alpha, 0.01f)
        assertEquals(0.5f, tokens.accentRing.alpha, 0.01f)
        assertEquals(0xFF000000.toInt(), tokens.onPrimary.toArgb())
        val compact = designTokensFrom(Prefs(controlSize = 0))
        assertEquals(60f, compact.component.playControlSize.value, 0.01f)
        assertEquals(40f, compact.component.iconCircleSize.value, 0.01f)
    }

    @Test fun playerBlocksDefaultAndSerialization() {
        // Bloque 2: default = reproductor previo; JSON canónico coincide.
        assertEquals(DEFAULT_PLAYER_BLOCKS, Prefs().playerBlocks())
        assertEquals(DEFAULT_PLAYER_BLOCKS_JSON, Prefs().playerBlocksJson)
        assertEquals(
            DEFAULT_PLAYER_BLOCKS_JSON,
            serializePlayerBlocks(DEFAULT_PLAYER_BLOCKS),
        )
        assertEquals(DEFAULT_PLAYER_BLOCKS, parsePlayerBlocks(DEFAULT_PLAYER_BLOCKS_JSON))
        // Round-trip de una composición reordenada con letras.
        val custom = listOf(
            PlayerBlock.LYRICS, PlayerBlock.TITLE, PlayerBlock.ARTIST,
            PlayerBlock.SEEKBAR, PlayerBlock.CONTROLS,
        )
        assertEquals(custom, parsePlayerBlocks(serializePlayerBlocks(custom)))
        // Array vacío válido; inválido -> null y Prefs cae al default.
        assertEquals(emptyList<PlayerBlock>(), parsePlayerBlocks("[]"))
        assertEquals(null, parsePlayerBlocks("no json"))
        assertEquals(null, parsePlayerBlocks("{\"cover\":1}"))
        assertEquals(DEFAULT_PLAYER_BLOCKS, Prefs(playerBlocksJson = "basura").playerBlocks())
        // Ids desconocidos fuera y duplicados deduplicados en orden.
        assertEquals(
            listOf(PlayerBlock.COVER, PlayerBlock.TITLE),
            parsePlayerBlocks("[\"cover\",\"inventado\",\"title\",\"cover\"]"),
        )
    }

    @Test fun playerBlocksAddRemoveMove() {
        var blocks = DEFAULT_PLAYER_BLOCKS
        // Letras no viene por defecto: se añade donde se toca el +.
        assertTrue(PlayerBlock.LYRICS in availablePlayerBlocks(blocks))
        blocks = addPlayerBlock(blocks, PlayerBlock.LYRICS, 1)
        assertEquals(PlayerBlock.LYRICS, blocks[1])
        // Añadir uno ya presente no duplica; índice se recorta.
        assertEquals(blocks, addPlayerBlock(blocks, PlayerBlock.LYRICS, 0))
        assertEquals(
            PlayerBlock.LYRICS,
            addPlayerBlock(DEFAULT_PLAYER_BLOCKS, PlayerBlock.LYRICS, 99).last(),
        )
        // Quitar y reordenar con topes en los extremos.
        blocks = removePlayerBlock(blocks, PlayerBlock.COVER)
        assertTrue(PlayerBlock.COVER !in blocks)
        val moved = movePlayerBlock(blocks, PlayerBlock.CONTROLS, -1)
        assertEquals(
            blocks.indexOf(PlayerBlock.CONTROLS) - 1,
            moved.indexOf(PlayerBlock.CONTROLS),
        )
        assertEquals(blocks, movePlayerBlock(blocks, blocks.first(), -1))
        assertEquals(blocks, movePlayerBlock(blocks, blocks.last(), 1))
        assertEquals(blocks, movePlayerBlock(blocks, PlayerBlock.COVER, 1))
        // Reset a diseño por defecto.
        assertEquals(
            DEFAULT_PLAYER_BLOCKS,
            Prefs().withPlayerBlocks(blocks)
                .withPlayerBlocks(DEFAULT_PLAYER_BLOCKS).playerBlocks(),
        )
    }

    @Test fun profileWithoutPlayerBlocksKeepsComposition() {
        // Perfil v4 anterior al Bloque 2 (sin el campo): no pisa la
        // composición actual ni los demás campos.
        val custom = listOf(PlayerBlock.TITLE, PlayerBlock.CONTROLS)
        val cur = Prefs(crossfadeSec = 9).withPlayerBlocks(custom)
        val back = cur.applyProfileJson(
            "{\"app\":\"Music-lyrics\",\"version\":4,\"schema\":4,\"themeMode\":\"DARK\"}"
        )!!
        assertEquals(custom, back.playerBlocks())
        assertEquals(9, back.crossfadeSec)
        // Con el campo inválido conserva; con válido canonicaliza.
        val invalid = cur.applyProfileJson(
            "{\"app\":\"Music-lyrics\",\"schema\":4,\"playerBlocksJson\":\"basura\"}"
        )!!
        assertEquals(custom, invalid.playerBlocks())
        val imported = Prefs().applyProfileJson(
            "{\"app\":\"Music-lyrics\",\"schema\":4," +
                "\"playerBlocksJson\":\"[\\\"lyrics\\\",\\\"cover\\\",\\\"lyrics\\\"]\"}"
        )!!
        assertEquals(
            listOf(PlayerBlock.LYRICS, PlayerBlock.COVER), imported.playerBlocks(),
        )
        // Sección Diseño del reproductor también captura/aplica bloques.
        val sectionJson = SectionProfileCodec.captureValues(
            ProfileSection.PLAYER_DESIGN, cur,
        )
        val sectionBack = SectionProfileCodec.applyValues(
            ProfileSection.PLAYER_DESIGN, sectionJson, Prefs(),
        ).prefs
        assertEquals(custom, sectionBack.playerBlocks())
    }

    @Test fun titleArtistColorOverridesAreIndependent() {
        // Círculos arcoíris: título y artista guardan override de
        // componente (rol text) sin tocarse ni teñir otras pantallas.
        var prefs = Prefs(themeText = 0xFF000010.toInt())
        prefs = prefs.withComponentOverride(
            TokenComponent.TITULO, "text", 0xFF0000AA.toInt(),
        )
        prefs = prefs.withComponentOverride(
            TokenComponent.ARTISTA, "text", 0x800000BB.toInt(),
        )
        assertEquals(0xFF0000AA.toInt(), designTokensFrom(
            prefs, TokenScreen.REPRODUCTOR, TokenComponent.TITULO,
        ).semantic.text.toArgb())
        assertEquals(0x800000BB.toInt(), designTokensFrom(
            prefs, TokenScreen.REPRODUCTOR, TokenComponent.ARTISTA,
        ).semantic.text.toArgb())
        assertEquals(0xFF000010.toInt(), designTokensFrom(
            prefs, TokenScreen.BIBLIOTECA,
        ).semantic.text.toArgb())
        // Viajan en el perfil global y el reset vuelve al heredado.
        val back = Prefs().applyProfileJson(prefs.toProfileJson())!!
        assertEquals(prefs.componentOverridesJson, back.componentOverridesJson)
        val reset = prefs
            .withComponentOverride(TokenComponent.TITULO, "text", null)
            .withComponentOverride(TokenComponent.ARTISTA, "text", null)
        assertEquals(0xFF000010.toInt(), designTokensFrom(
            reset, TokenScreen.REPRODUCTOR, TokenComponent.TITULO,
        ).semantic.text.toArgb())
    }
}
