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
}
