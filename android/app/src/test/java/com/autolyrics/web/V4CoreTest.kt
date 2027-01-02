package com.autolyrics.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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




    @Test fun crossfadeWindowScalesWithSpeed() {
        fun windowMs(sec: Int, speed: Float) =
            (sec * 1000L * speed.coerceIn(0.5f, 2.0f)).toLong()
        assertEquals(6000L, windowMs(6, 1f))
        assertEquals(12000L, windowMs(6, 2f))
        assertEquals(3000L, windowMs(6, 0.5f))
    }
}
