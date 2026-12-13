package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroInAppVideoTest{
    @Test fun selectingVideoStartsNativePlaybackEvenIfAudioWasPaused(){
        assertTrue(neroVideoSwitchShouldPlay(false,true,false))
        assertTrue(neroVideoSwitchShouldPlay(false,true,true))
    }
    @Test fun qualityChangesAndAudioReturnPreservePlaybackIntent(){
        assertFalse(neroVideoSwitchShouldPlay(true,true,false))
        assertTrue(neroVideoSwitchShouldPlay(true,true,true))
        assertFalse(neroVideoSwitchShouldPlay(true,false,false))
        assertTrue(neroVideoSwitchShouldPlay(true,false,true))
    }
}
