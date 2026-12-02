package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroGenreDiscoveryTest{
    @Test fun pagodeRejectsUnrelatedArtists(){
        val genre=requireNotNull(genreForQuery("pagode novidades"))
        assertTrue(genre.matchesArtist("Grupo Menos É Mais - Topic"))
        assertTrue(genre.matchesArtist("Turma do Pagode"))
        assertFalse(genre.matchesArtist("Clayton & Romário"))
        assertFalse(genre.matchesArtist("Hugo & Guilherme"))
        assertFalse(genre.matchesArtist("MC Tuto"))
        assertNull(genreForQuery("pagode do ex amor"))
    }
    @Test fun genresRecognizeLabelsAndAliases(){
        assertEquals("Sertanejo",genreForQuery("sertanejo novidades")?.label)
        assertTrue(requireNotNull(genreForQuery("Sertanejo")).matchesArtist("Clayton & Romário"))
        assertEquals("Pop Brasil",genreForQuery("Pop")?.label)
        assertNotNull(genreForQuery("classica"))
    }
    @Test fun expandedGenresShareDiscoveryAndReleaseOptions(){
        assertEquals(listOf("Sertanejo","Funk","Pagode","Gospel","Forró","Piseiro","Arrocha","Trap","Hip-hop","Pop","Samba","MPB"),neroGenreLabels.take(12))
        assertEquals(46,neroGenres.size)
        assertEquals(46,neroGenreLabels.size)
        assertEquals(47,neroReleaseGenreOptions.size)
        assertEquals(neroGenreLabels.size,neroGenreLabels.distinct().size)
        assertTrue(neroGenreLabels.all{genreForQuery(it)!=null})
        assertEquals("Funk",genreForQuery("funk carioca novidades")?.label)
        assertEquals("Funk",djGenre("funk brasileiro pra festa")?.label)
        assertEquals("Brega funk",djGenre("brega funk para treino")?.label)
        assertEquals("Rock nacional",djGenre("rock nacional animado")?.label)
        assertEquals("Piseiro",genreForQuery("pisadinha")?.label)
        assertEquals("Pop internacional",djGenre("pop internacional")?.label)
        assertEquals("R&B",genreForQuery("rnb")?.label)
        assertEquals(listOf("funk carioca"),radarGenres(listOf("MC Tuto")))
        assertFalse(requireNotNull(genreForQuery("Funk")).matchesArtist("Clayton & Romário"))
    }
    @Test fun grooveSmgReplacesFormerCategory(){
        val groove=requireNotNull(genreForQuery("groove smg"))
        assertEquals("Groove SMG",groove.label)
        assertEquals(listOf("GROOVE SMG"),groove.artists)
        assertEquals(groove,genreForQuery("GROOVESMG"))
        assertEquals(groove,genreForQuery("Groove SMG novidades"))
        assertEquals(groove,djGenre("quero groove smg para relaxar"))
        assertEquals("Gospel",genreForQuery("gospel")?.label)
        assertNull(genreForQuery("Gospel AI"))
        assertNull(genreForQuery("Gospel IA"))
        assertFalse("Gospel AI" in neroGenreLabels)
        assertTrue(groove.matchesArtist("GROOVE SMG - Topic"))
        assertFalse(groove.matchesArtist("Hikari de Jesus"))
        assertFalse(groove.matchesArtist("Kiara Iasmine"))
        assertFalse(groove.matchesArtist("Geração de Anjos"))
        assertFalse(groove.matchesArtist("Gabriela Rocha"))
        assertTrue("Groove SMG" in neroFeaturedGenreLabels)
        assertTrue(("Groove SMG" to "groove smg") in neroReleaseGenreOptions)
        val hit=NativeMusicHit("abcdefghijk","Essência","GROOVE SMG",100)
        val unrelated=NativeMusicHit("abcdefghijl","Louvor","Kiara Iasmine",100)
        assertEquals(listOf(hit),genreTracks(groove,listOf(unrelated,hit,hit)))
    }
    @Test fun grooveWorshipIsAdjacentAndSeparatelyCurated(){
        assertEquals(listOf("Groove SMG","Groove Worship"),neroFeaturedGenreLabels.takeLast(2))
        val worship=requireNotNull(genreForQuery("Groove Worship"))
        assertEquals(worship,genreForQuery("grooveworship"))
        assertEquals(worship,djGenre("quero groove worship"))
        assertTrue(("Groove Worship" to "groove worship") in neroReleaseGenreOptions)
        assertTrue(worship.matchesArtist("Groove Worship - Topic"))
        assertTrue(worship.matchesArtist("Black Music Gospel BR, FLOW RECORDS & Groove Worship"))
        assertTrue(worship.matchesArtist("Groove Worship, Black Music Gospel BR, FLOW RECORDS, Lab do Groove"))
        assertFalse(worship.matchesArtist("Black Music Gospel BR"))
        assertFalse(worship.matchesArtist("Groove SMG"))
        assertFalse(worship.matchesArtist("Groove Worship Brasil"))
        assertFalse(requireNotNull(genreForQuery("Groove SMG")).matchesArtist("Groove Worship"))
        val good=NativeMusicHit("abcdefghijk","Aleluia","Groove Worship, Black Music Gospel BR",100)
        val unrelated=NativeMusicHit("abcdefghijl","Outra música","Groove SMG",100)
        assertEquals(listOf(good),genreTracks(worship,listOf(unrelated,good,good)))
    }
    @Test fun selectionPreservesOnlyCuratedArtists(){
        val genre=requireNotNull(genreForQuery("Pagode"))
        val good=NativeMusicHit("abcdefghijk","Pagode","Sorriso Maroto",100)
        val bad=NativeMusicHit("abcdefghijl","Sertanejo","Clayton & Romário",100)
        assertEquals(listOf(good),genreTracks(genre,listOf(bad,good,good)))
    }
}
