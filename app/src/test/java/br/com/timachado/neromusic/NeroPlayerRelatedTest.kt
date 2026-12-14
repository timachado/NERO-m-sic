package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroPlayerRelatedTest{
    private val seed=NativeMusicHit("abcdefghijk","Faixa","MC JVILA",180)
    private val other=NativeMusicHit("abcdefghijl","Outra faixa","MC JVILA - Topic",200)
    @Test fun unclassifiedArtistCanStillHaveRelatedTracks(){
        assertTrue(neroContinuity(seed).genres.isEmpty())
        assertEquals(listOf(other),playerRelatedFallback(seed,listOf(seed,other,other,other.copy(id="abcdefghijm",artist="Outro artista")),emptySet()))
    }
    @Test fun excludesCurrentAndAlbumTracks(){
        assertTrue(playerRelatedFallback(seed,listOf(seed,other),setOf("youtube:"+other.id)).isEmpty())
    }
    @Test fun unknownArtistDoesNotInventMatches(){
        assertTrue(playerRelatedFallback(seed.copy(artist="unknown"),listOf(other.copy(artist="unknown")),emptySet()).isEmpty())
    }
}
