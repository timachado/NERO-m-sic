package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroVibeTest {
    private val pagode=NativeMusicHit("12345678901","Resenha","Dilsinho",0L)
    private val rock=NativeMusicHit("12345678902","Treino","Artista",0L)
    @Test fun localTime() {
        assertEquals(Vibe.NIGHT,momentVibe(4,false))
        assertEquals(Vibe.MORNING,momentVibe(5,true))
        assertEquals(Vibe.PARTY,momentVibe(17,true))
        assertEquals(Vibe.GYM,momentVibe(17,false))
        assertEquals(Vibe.LOVE,momentVibe(20,false))
    }
    @Test fun personalRanking() {
        val rows=listOf(rock,pagode)
        assertEquals(pagode,vibeTracks(Vibe.PARTY,rows,emptyList(),emptySet(),10L).first())
        assertEquals(rock,vibeTracks(Vibe.GYM,rows,emptyList(),emptySet(),10L).first())
    }
    @Test fun noHiddenOrDuplicate() {
        assertEquals(listOf(rock),vibeTracks(Vibe.PARTY,listOf(rock,pagode),listOf(rock),setOf("youtube:"+pagode.id),0))
        assertTrue(vibeTracks(Vibe.NEW,listOf(rock),listOf(rock,pagode),setOf(pagode.id),0).isEmpty())
    }
    @Test fun dailyRotationAndLimit() {
        val rows=(1..60).map{rock.copy(id=it.toString().padStart(11,'0'))}
        fun daily(day:Long)=vibeTracks(Vibe.NEW,emptyList(),rows,emptySet(),day)
        assertEquals(20,daily(1).size)
        assertEquals(daily(1),daily(1))
        assertNotEquals(daily(1),daily(2))
    }
}
