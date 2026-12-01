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
        assertEquals(45,neroGenres.size)
        assertEquals(45,neroGenreLabels.size)
        assertEquals(46,neroReleaseGenreOptions.size)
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
    @Test fun gospelAiIsSeparateAndDiscoverable(){
        val ai=requireNotNull(genreForQuery("Gospel IA"))
        assertEquals("Gospel AI",ai.label)
        assertEquals(ai,genreForQuery("gospel ai novidades"))
        assertEquals(ai,djGenre("quero gospel ia para relaxar"))
        assertEquals("Gospel",genreForQuery("gospel")?.label)
        assertTrue(ai.matchesArtist("Hikari de Jesus - Topic"))
        assertTrue(ai.matchesArtist("Geração de Anjos"))
        assertFalse(ai.matchesArtist("Gabriela Rocha"))
        assertFalse(requireNotNull(genreForQuery("Gospel")).matchesArtist("Hikari de Jesus"))
        assertTrue("Gospel AI" in neroFeaturedGenreLabels)
        assertTrue(("Gospel AI" to "gospel ai") in neroReleaseGenreOptions)
        val hit=NativeMusicHit("abcdefghijk","Louvor","Kiara Iasmine",100)
        val ordinary=NativeMusicHit("abcdefghijl","Louvor","Fernandinho",100)
        assertEquals(listOf(hit),genreTracks(ai,listOf(ordinary,hit,hit)))
    }
    @Test fun selectionPreservesOnlyCuratedArtists(){
        val genre=requireNotNull(genreForQuery("Pagode"))
        val good=NativeMusicHit("abcdefghijk","Pagode","Sorriso Maroto",100)
        val bad=NativeMusicHit("abcdefghijl","Sertanejo","Clayton & Romário",100)
        assertEquals(listOf(good),genreTracks(genre,listOf(bad,good,good)))
    }
}
