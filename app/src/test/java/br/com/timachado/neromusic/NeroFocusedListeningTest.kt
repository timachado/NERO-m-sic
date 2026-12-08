package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test

class NeroFocusedListeningTest{
    private fun hit(id:String)=NativeMusicHit(id,id,"Artista",120)
    private val a=hit("abcdefghijk")
    private val b=hit("abcdefghijl")
    private val c=hit("abcdefghijm")
    private val d=hit("abcdefghijn")
    @Test fun rankRefreshDoesNotMovePlayingCard(){
        val original=neroFocusedListeningRows(listOf(a,b,c),emptyList(),b.id)
        val refreshed=neroFocusedListeningRows(listOf(c,a,b,d),original.map{it.id},b.id)
        assertEquals(listOf(a,b,c,d),refreshed)
        assertEquals(1,refreshed.indexOf(b))
    }
    @Test fun newTrackUsesNewRankAndCanBeFocusedOutsideTopTen(){
        assertEquals(listOf(c,b,a),neroFocusedListeningRows(listOf(c,b,a),emptyList(),a.id))
        assertEquals(listOf(a,d),neroFocusedListeningRows(listOf(a,b,c,d),emptyList(),d.id,2))
    }
    @Test fun hiddenOrRemovedTracksDisappearAndMissingCurrentDoesNotInventHistory(){
        assertEquals(listOf(b,c,d),neroFocusedListeningRows(listOf(b,c,d),listOf(a.id,b.id,c.id),b.id))
        assertEquals(listOf(c,b),neroFocusedListeningRows(listOf(c,b),listOf(a.id,b.id),a.id))
        assertEquals(listOf(c,b),neroFocusedListeningRows(listOf(c,b),listOf(b.id,c.id),null))
    }
}
