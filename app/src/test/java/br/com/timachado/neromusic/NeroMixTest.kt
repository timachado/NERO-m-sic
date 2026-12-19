package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroMixTest {
    @Test fun respectsDurationAndSetting() {
        assertEquals(0L, fadeWindow(0, 60000))
        assertEquals(0L, fadeWindow(13, 60000))
        assertEquals(0L, fadeWindow(5, -1))
        assertEquals(0L, fadeWindow(12, 29999))
        assertEquals(12000L, fadeWindow(12, 30000))
    }

    @Test fun boundedVolume() {
        assertEquals(0f, mixFraction(-10, 100), 0f)
        assertEquals(0.5f, mixFraction(50, 100), 0f)
        assertEquals(1f, mixFraction(150, 100), 0f)
        assertEquals(1f, mixFraction(0, 0), 0f)
    }

    @Test fun neverAmplifiesAndReleasesSmoothly() {
        val level = NeroLevel()
        assertEquals(1.0, level.update(0.0, 0.02, true), 0.0)
        repeat(100) { level.update(100000000.0, 0.02, true) }
        assertEquals(0.46, level.gain, 0.001)
        val before = level.gain
        assertTrue(level.update(0.0, 0.02, true) in before..0.48)
        repeat(100) { level.update(100000000.0, 0.02, false) }
        assertEquals(1.0, level.gain, 0.0)
        level.reset()
        assertEquals(1.0, level.gain, 0.0)
    }
}
