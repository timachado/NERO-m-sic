package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class NeroSafePlaybackTest{
    @Test fun terminalSourcesAreNotRetried(){
        assertTrue(neroAudioTerminalSource(listOf(NeroNoAudioStream())))
        assertTrue(neroAudioTerminalSource(listOf(NeroNoTrackDuration())))
        assertFalse(neroAudioTerminalSource(listOf(java.net.SocketTimeoutException())))
    }
    @Test fun validPcmWav(){
        val data=neroDiagnosticWav(440)
        val b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF",String(data,0,4))
        assertEquals("WAVE",String(data,8,4))
        assertEquals(data.size-8,b.getInt(4))
        assertEquals(1,b.getShort(20).toInt())
        assertEquals(1,b.getShort(22).toInt())
        assertEquals(16000,b.getInt(24))
        assertEquals(16,b.getShort(34).toInt())
        assertEquals(64000,b.getInt(40))
        assertEquals(64044,data.size)
        assertTrue((44 until data.size step 2).all{kotlin.math.abs(b.getShort(it).toInt())<=1800})
        assertFalse(data.contentEquals(neroDiagnosticWav(660)))
    }
}
