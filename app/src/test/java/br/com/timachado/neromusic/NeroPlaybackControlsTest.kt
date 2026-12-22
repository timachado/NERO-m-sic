package br.com.timachado.neromusic
import androidx.media3.common.Player
import org.junit.Assert.*
import org.junit.Test
class NeroPlaybackControlsTest{
    @Test fun queuedContinuationRespectsPauseAndOwnership(){
        assertTrue(neroContinueQueuedAudio(true,true,false,false,false))
        assertFalse(neroContinueQueuedAudio(false,true,false,false,false))
        assertFalse(neroContinueQueuedAudio(true,false,false,false,false))
        assertFalse(neroContinueQueuedAudio(true,true,true,false,false))
        assertFalse(neroContinueQueuedAudio(true,true,false,true,false))
        assertFalse(neroContinueQueuedAudio(true,true,false,false,true))
    }
    @Test fun genericFailureIncludesDiagnosticCode(){
        assertTrue(neroPlaybackErrorMessage(4001).contains("Media3 4001"))
    }
    @Test fun bufferingCanBePaused(){
        assertEquals(NeroPlaybackAction.PAUSE,neroPlaybackAction(true,Player.STATE_BUFFERING))
        assertEquals(NeroPlaybackAction.RESUME,neroPlaybackAction(false,Player.STATE_BUFFERING))
    }
    @Test fun failedPlaybackPreparesAgainAndEndedRestarts(){
        assertEquals(NeroPlaybackAction.PREPARE,neroPlaybackAction(true,Player.STATE_IDLE))
        assertEquals(NeroPlaybackAction.RESTART,neroPlaybackAction(true,Player.STATE_ENDED))
        assertFalse(neroPlayRequested(true,Player.STATE_IDLE))
        assertFalse(neroPlayRequested(true,Player.STATE_ENDED))
    }
    @Test fun readyControlsMatchPlaybackIntent(){
        assertEquals(NeroPlaybackAction.PAUSE,neroPlaybackAction(true,Player.STATE_READY))
        assertEquals(NeroPlaybackAction.RESUME,neroPlaybackAction(false,Player.STATE_READY))
    }
    @Test fun relativeSeekUsesTenSecondsAndClampsToTrack(){
        assertEquals(20000L,neroTenSecondTarget(30000L,120000L,false))
        assertEquals(40000L,neroTenSecondTarget(30000L,120000L,true))
        assertEquals(0L,neroTenSecondTarget(3000L,120000L,false))
        assertEquals(120000L,neroTenSecondTarget(115000L,120000L,true))
        assertEquals(120000L,neroTenSecondTarget(130000L,120000L,true))
        assertNull(neroTenSecondTarget(1000L,0L,true))
        assertNull(neroTenSecondTarget(-1L,10000L,false))
    }
    @Test fun videoRetryNeverTargetsAnotherTrackOrQuality(){
        assertTrue(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",true,0,0,Player.STATE_BUFFERING))
        assertTrue(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",true,360,360,Player.STATE_IDLE))
        assertFalse(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijl",true,0,0,Player.STATE_BUFFERING))
        assertFalse(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",false,0,0,Player.STATE_BUFFERING))
        assertFalse(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",true,360,720,Player.STATE_BUFFERING))
        assertFalse(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",true,0,0,Player.STATE_READY))
    }
}
