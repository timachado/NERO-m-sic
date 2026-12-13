package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroClipSearchTest{
    @Test fun clipSearchUsesTrackAndArtist(){
        assertEquals("SET DO JAPA NK 2.0 DJ Japa NK",neroClipSearchQuery("SET DO JAPA NK 2.0","DJ Japa NK - Topic"))
        assertEquals("Faixa",neroClipSearchQuery(" Faixa ",""))
        assertEquals("",neroClipSearchQuery("",""))
        assertTrue(neroClipSearchQuery("x".repeat(200),"y".repeat(100)).length<=100)
    }
}
