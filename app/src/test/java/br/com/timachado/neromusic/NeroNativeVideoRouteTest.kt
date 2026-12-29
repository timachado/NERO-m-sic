package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroNativeVideoRouteTest {
    @Test fun explicitVideoSelectionAlwaysStartsPlayback(){
        assertTrue(neroVideoSwitchShouldPlay(false,true,false))
        assertTrue(neroVideoSwitchShouldPlay(false,true,true))
    }
    @Test fun qualityAndReturningToAudioPreservePlaybackIntent(){
        assertTrue(neroVideoSwitchShouldPlay(true,true,true))
        assertTrue(neroVideoSwitchShouldPlay(true,false,true))
        assertFalse(neroVideoSwitchShouldPlay(true,true,false))
        assertFalse(neroVideoSwitchShouldPlay(true,false,false))
    }
}
