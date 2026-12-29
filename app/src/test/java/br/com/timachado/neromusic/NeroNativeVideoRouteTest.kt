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
    @Test fun failedVideoReturnsToOriginalAudioPosition(){
        assertEquals(53_000L,neroVideoReturnPosition(0L,0L,53_000L,true))
        assertEquals(53_000L,neroVideoReturnPosition(99_000L,120_000L,53_000L,true))
        assertEquals(53_000L,neroVideoReturnPosition(0L,-1L,53_000L,false))
        assertEquals(61_000L,neroVideoReturnPosition(61_000L,120_000L,53_000L,false))
    }
    @Test fun failedVideoRestoresAudioIntentWithoutOverridingIntentionalPause(){
        assertTrue(neroVideoReturnShouldPlay(false,true,true))
        assertTrue(neroVideoReturnShouldPlay(true,false,false))
        assertFalse(neroVideoReturnShouldPlay(false,false,true))
        assertFalse(neroVideoReturnShouldPlay(false,true,false))
    }

}
