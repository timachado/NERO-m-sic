package br.com.timachado.neromusic
import androidx.media3.common.PlaybackParameters
import org.junit.Assert.*
import org.junit.Test
class NeroTempoPitchTest {
    @Test fun defaultsAndOctaves(){
        assertEquals(1f,NeroTempoPitch().speed,0.0001f)
        assertEquals(1f,NeroTempoPitch().pitch,0.0001f)
        assertEquals(2f,NeroTempoPitch(semitones=12).pitch,0.0001f)
        assertEquals(.5f,NeroTempoPitch(semitones=-12).pitch,0.0001f)
    }
    @Test fun independentControlsAndBounds(){
        assertEquals(1.5f,NeroTempoPitch(15,0).speed,0.0001f)
        assertEquals(1f,NeroTempoPitch(15,0).pitch,0.0001f)
        assertEquals(1f,NeroTempoPitch(10,3).speed,0.0001f)
        assertEquals(1.189207f,NeroTempoPitch(10,3).pitch,0.0001f)
        assertEquals(.5f,NeroTempoPitch(-99,0).speed,0.0001f)
        assertEquals(2f,NeroTempoPitch(99,99).speed,0.0001f)
    }
    @Test fun roundTripPreservesSteps(){
        for(speed in 5..20)for(tone in -12..12){
            val value=NeroTempoPitch(speed,tone)
            assertEquals(value,NeroTempoPitch.from(value.parameters()))
        }
        assertEquals(NeroTempoPitch(),NeroTempoPitch.from(PlaybackParameters.DEFAULT))
    }
    @Test fun blocksStaleTrackVideoAndTogether(){
        assertTrue(neroCanAdjustTempoPitch(true,false,false,true,true))
        assertFalse(neroCanAdjustTempoPitch(true,false,false,true,false))
        assertFalse(neroCanAdjustTempoPitch(false,false,false,true,true))
        assertFalse(neroCanAdjustTempoPitch(true,true,false,true,true))
        assertFalse(neroCanAdjustTempoPitch(true,false,true,true,true))
        assertFalse(neroCanAdjustTempoPitch(true,false,false,false,true))
    }
}
