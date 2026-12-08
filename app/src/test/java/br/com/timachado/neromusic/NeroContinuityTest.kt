package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test

class NeroContinuityTest{
    private fun hit(id:String,artist:String)=NativeMusicHit(id,"Faixa",artist,120)
    private val funk=hit("abcdefghijk","MC Tuto - Topic")
    private val funk2=hit("abcdefghijl","MC Hariel")
    private val wrong=hit("abcdefghijm","Roberta Miranda")
    private val pagode=hit("abcdefghijn","Sorriso Maroto")
    @Test fun funkRejectsSertanejoAndPagode(){
        val profile=neroContinuity(funk,"Funk")
        assertEquals("Funk",profile.genreLabel)
        assertEquals(listOf(funk2),neroContinuityRank(funk,profile,listOf(listOf(wrong,funk,funk2,pagode,funk2)),emptySet()))
        assertEquals(listOf(funk,funk2),neroContextualSearchQueue(funk,listOf(wrong,funk,funk2,pagode),"funk"))
        assertTrue(neroContinuityQueries(funk,profile).size<=4)
    }
    @Test fun inferGenreAndExcludeHidden(){
        val profile=neroContinuity(funk)
        assertEquals("Funk",profile.genreLabel)
        assertTrue(neroContinuityRank(funk,profile,listOf(listOf(funk2,wrong)),setOf("youtube:"+funk2.id)).isEmpty())
        assertEquals("Sertanejo",neroContinuity(wrong,"Funk").genreLabel)
        assertEquals("Pagode",neroContinuity(pagode).genreLabel)
    }
    @Test fun ambiguousArtistRequiresSharedGenres(){
        val seed=hit("abcdefghijk","João Gomes")
        val forroOnly=hit("abcdefghijl","Wesley Safadão")
        val shared=hit("abcdefghijm","Zé Vaqueiro")
        val inferred=neroContinuity(seed)
        assertNull(inferred.genreLabel)
        assertFalse(inferred.accepts(forroOnly))
        assertTrue(inferred.accepts(shared))
        assertTrue(neroContinuity(seed,"Forró").accepts(forroOnly))
    }
    @Test fun unknownGenreNeverInventsContinuation(){
        val unknown=hit("abcdefghijk","Artista não catalogado")
        assertTrue(neroContinuityQueries(unknown,neroContinuity(unknown,"Funk")).isEmpty())
        assertEquals(listOf(unknown),neroContextualSearchQueue(unknown,listOf(wrong,funk2),"Funk"))
    }
    @Test fun semiNuaSearchRecognizesCollaborationsWithoutGenreMenu(){
        val seed=NativeMusicHit("Dyz6--f1FgE","Semi Nua","MC GP, MC Meno K, Aaron Modesto, MC RN do Capão, DU'L, MC Rick, DJ Guh Mix, Marquinho no Beat, MC Ryan SP, MC Negão Original",548)
        val profile=neroContinuity(seed,"Semi Nua")
        assertEquals("Funk",profile.genreLabel)
        assertEquals("Funk",neroContinuity(hit("abcdefghijk","MC Negão Original - Topic")).genreLabel)
        assertEquals(listOf(seed,funk2),neroContextualSearchQueue(seed,listOf(seed,wrong,funk2),"Semi Nua"))
        assertEquals(listOf(funk2),neroContinuityRank(seed,profile,listOf(listOf(wrong,funk2)),emptySet()))
        assertTrue(neroContinuityQueries(seed,profile).contains("MC GP"))
    }
    @Test fun conflictingKnownCreditsDoNotAssumeGenre(){
        assertTrue(neroContinuityGenres("MC GP & Roberta Miranda").isEmpty())
        assertEquals("Sertanejo",neroContinuity(hit("abcdefghijk","Jorge e Mateus")).genreLabel)
        assertTrue(neroContinuityGenres("MC Artista Desconhecido").isEmpty())
    }
}
