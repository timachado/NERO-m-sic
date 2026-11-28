package br.com.timachado.neromusic

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class NeroLyricsValidationTest{
    @Test fun pngNeverBecomesLyrics(){
        val png=byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a,0,0,0,13,0x49,0x48,0x44,0x52)
        assertTrue(runCatching{decodeLyricText(png)}.isFailure)
        assertTrue(parseLyrics(png.toString(Charsets.UTF_8)).isEmpty())
        assertFalse(acceptedLyricDocument("image.png","image/png"))
        assertFalse(acceptedLyricDocument("image.txt","image/png"))
    }
    @Test fun rejectsMalformedUtf8AndControls(){
        assertTrue(runCatching{decodeLyricText(byteArrayOf(0xC3.toByte(),0x28))}.isFailure)
        assertTrue(parseLyrics("Verso\u0000inválido").isEmpty())
        assertTrue(parseLyrics("Verso\uFFFDinválido").isEmpty())
        assertTrue(parseLyrics("%PDF-1.7\nArquivo PDF").isEmpty())
    }
    @Test fun acceptsRealLyricsWithAccentsAndTiming(){
        val value="\uFEFF[ar:Artista]\r\n[00:01.200]Coração 🎵\r\n[00:04.500]Canção"
        assertEquals(listOf(LyricLine(1200L,"Coração 🎵"),LyricLine(4500L,"Canção")),parseLyrics(decodeLyricText(value.toByteArray(Charsets.UTF_8))))
        assertEquals(listOf(LyricLine(null,"Meu coração")),parseLyrics("Meu coração"))
        assertTrue(acceptedLyricDocument("letra.LRC","application/octet-stream"))
        assertTrue(acceptedLyricDocument("letra.txt","text/plain"))
        assertFalse(acceptedLyricDocument("audio.mp3","application/octet-stream"))
    }
    @Test fun boundedFileRead(){
        assertTrue(runCatching{readLyricBytes(ByteArrayInputStream(ByteArray(MAX_LYRICS_BYTES+1)))}.isFailure)
    }
}
