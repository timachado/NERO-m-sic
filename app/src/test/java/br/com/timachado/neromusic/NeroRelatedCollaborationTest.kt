package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroRelatedCollaborationTest{
    private val seed=NativeMusicHit("abcdefghijk","Faixa","Netto Brito feat. Luan Pereira LP",160)
    private val own=NativeMusicHit("abcdefghijl","Outra","Netto Brito - Topic",180)
    private val guest=NativeMusicHit("abcdefghijm","Outra","Luan Pereira LP",200)
    @Test fun searchesIndividualCredits(){
        assertEquals(listOf("Netto Brito","Luan Pereira LP"),playerRelatedQueries(seed.artist))
    }
    @Test fun acceptsSharedCreditNotUnrelatedArtists(){
        assertEquals(listOf(own,guest),playerRelatedFallback(seed,listOf(seed,own,guest,own.copy(id="abcdefghijn",artist="Outro artista"),own),emptySet()))
    }
    @Test fun keepsDuoIntact(){
        assertEquals(listOf("Hugo e Guilherme"),playerRelatedQueries("Hugo e Guilherme"))
    }
}
