package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroAccountTasteTest{
    @Test fun savedSignalsDontDoubleCountRepeatedSongsOrFavorites(){
        val liked=OnlineRef("youtube:abcdefghijk","One","Ferrugem")
        val saved=OnlineRef("youtube:bcdefghijkl","Two","Dilsinho")
        val library=CloudLibrarySnapshot(listOf(liked),listOf(OnlineList("1","A",listOf(liked,saved)),OnlineList("2","B",listOf(saved))),albums=listOf(CloudAlbum("album","Title","Péricles")))
        assertEquals(listOf("Dilsinho","Péricles"),neroTasteSavedArtists(library))
        assertEquals(listOf(liked.id,saved.id),neroTasteSavedTrackIds(library))
    }
    @Test fun tasteLearnsSavedArtistsAndPreservesHistoryOptOut(){
        val dna=musicalDna(emptyList(),emptyList(),listOf("Queen"),false,listOf("Dilsinho","Ferrugem"))
        assertTrue("Pagode" in dna.styles)
        assertTrue(dna.artists.any{it.name=="Dilsinho"&&it.saved==1})
        assertFalse(dna.artists.any{it.name=="Queen"})
    }
    @Test fun independentLibrariesHaveIndependentProfiles(){
        val a=musicalDna(listOf("Queen"),emptyList(),emptyList(),false)
        val b=musicalDna(listOf("Dilsinho"),emptyList(),emptyList(),false)
        assertTrue("Rock" in a.styles)
        assertTrue("Pagode" in b.styles)
        assertFalse(a.styles.contains("Pagode"))
        assertTrue(neroTasteSavedArtists(null).isEmpty())
    }
}
