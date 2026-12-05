package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroReorderTest {
    @Test fun movesInBothDirections(){
        val ids=listOf("a","b","c","d")
        assertEquals(listOf("d","a","b","c"),neroMoveOrder(ids,"d","a"))
        assertEquals(listOf("b","c","d","a"),neroMoveOrder(ids,"a","d"))
        assertEquals(ids,neroMoveOrder(ids,"a","missing"))
        assertEquals(ids,neroMoveOrder(ids,"a","a"))
    }
    @Test fun preservesUnavailableLocalPlaylistReferences(){
        assertEquals(listOf(3L,1L,99L,2L),neroMoveOrder(listOf(1L,99L,2L,3L),3L,1L))
    }
    @Test fun mergesAddedAndRemovedTracksWithoutDuplicates(){
        assertEquals(listOf("b","a","new"),neroMergeManualOrder(listOf("b","removed","a","b"),listOf("a","b","new")))
        assertEquals(listOf("x","y"),neroMergeManualOrder(emptyList(),listOf("x","y")))
    }
    @Test fun dropIsAtomicAndCancelIsSafe(){
        val state=NeroReorderState()
        state.start("a",12f);state.cancel()
        state.finish{_,_->fail("cancel must not save")}
        state.start("a",12f)
        state.finish{_,_->fail("same item must not save")}
        assertNull(state.source)
    }
}
