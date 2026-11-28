package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroTrackTapTest{
    @Test fun currentTrackOpensWithoutRestart(){
        var opened=0;var played=0
        dispatchNeroTrackTap(true,{opened++},{played++})
        assertEquals(1,opened);assertEquals(0,played)
    }
    @Test fun anotherTrackPlaysOnce(){
        var opened=0;var played=0
        dispatchNeroTrackTap(false,{opened++},{played++})
        assertEquals(0,opened);assertEquals(1,played)
    }
    @Test fun emptyCurrentTrackIsNeverMatched(){
        assertFalse(NeroNowPlaying().matches(""))
        assertFalse(NeroNowPlaying().matches(null))
        assertTrue(NeroNowPlaying(id="youtube:123").matches("youtube:123"))
    }
}
