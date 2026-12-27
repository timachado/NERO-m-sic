package br.com.timachado.neromusic

import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import org.junit.Assert.*
import org.junit.Test

class NeroStreamingStabilityTest {
    private val a=NeroHandoffTarget("local:first",0)
    private val b=NeroHandoffTarget("local:second",1)
    @Test fun streamingReserveIsBoundedAndRebufferUsesLargerReserve(){
        val p=NeroStreamingReserve
        assertTrue(p.maxMs>=p.minMs&&p.minMs>=p.rebufferMs&&p.rebufferMs>p.startMs)
        assertTrue(p.maxMs<=90000)
        assertEquals(45000,p.stuckBufferingMs)
    }
    @Test fun countsOnlyMidTrackBufferingOncePerEpisode(){
        val m=NeroInterruptionMeter()
        assertNull(m.sample(a,true,false,true,true,false,0))
        assertNull(m.sample(a,false,true,true,false,false,0))
        assertEquals(1,m.sample(a,false,false,true,true,false,9000)?.stalls)
        assertEquals(1,m.sample(a,false,false,true,true,false,9000)?.stalls)
        assertEquals(1,m.sample(a,false,true,true,false,false,9000)?.stalls)
        assertEquals(2,m.sample(a,false,false,true,true,false,18000)?.stalls)
        assertNull(m.sample(b,true,false,true,true,false,0))
    }
    @Test fun doesNotCountSeekPauseOrFocusLossAsBuffering(){
        val m=NeroInterruptionMeter()
        m.sample(a,true,true,true,false,false,0)
        assertNull(m.sample(a,true,false,true,true,false,30000))
        m.sample(a,false,true,true,false,false,30000)
        val pause=m.pause(a,Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,31000,100000)
        assertEquals(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,pause?.pauseReason)
        assertEquals(0,m.sample(a,false,false,false,true,true,31000)?.stalls)
        assertEquals(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            m.sample(a,false,true,true,false,false,31000)?.pauseReason)
    }
    @Test fun outputUnderrunsAreDistinctAndNeverCrossSelections(){
        val m=NeroInterruptionMeter()
        m.sample(a,true,true,true,false,false,0)
        assertNull(m.underrun(b,3000))
        assertEquals(1,m.underrun(a,5000)?.underruns)
        assertEquals(0,m.underrun(a,5000)?.stalls)
        assertNull(m.sample(b,true,false,true,true,false,0))
    }
    @Test fun secondRetryOnlyAfterMidTrackTransientFailure(){
        val budget=NeroAudioRetryBudget()
        val s=NeroAudioSelection("authorized:test",0)
        val timeout=PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        assertTrue(budget.tryUse(s,timeout,null,true,false,true,true))
        assertEquals(650L,budget.retryDelayMs())
        assertFalse(budget.tryUse(s,timeout,null,true,false,false,true))
        assertFalse(budget.tryUse(s,timeout,403,true,false,true,true))
        assertFalse(budget.tryUse(s,PlaybackException.ERROR_CODE_IO_UNSPECIFIED,null,true,false,true,true))
        assertTrue(budget.tryUse(s,timeout,null,true,false,true,true))
        assertEquals(1800L,budget.retryDelayMs())
        assertFalse(budget.tryUse(s,timeout,null,true,false,true,true))
    }

    @Test fun engineRecoveryOnlyForDocumentedStallsAndOutputErrors(){
        val code=PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
        assertNotNull(neroEngineFault(code,null))
        assertNotNull(neroEngineFault(PlaybackException.ERROR_CODE_UNSPECIFIED,StuckPlayerException.STUCK_BUFFERING_NO_PROGRESS))
        assertNotNull(neroEngineFault(PlaybackException.ERROR_CODE_UNSPECIFIED,StuckPlayerException.STUCK_PLAYING_NO_PROGRESS))
        assertNull(neroEngineFault(PlaybackException.ERROR_CODE_UNSPECIFIED,StuckPlayerException.STUCK_SUPPRESSED))
        assertNull(neroEngineFault(PlaybackException.ERROR_CODE_UNSPECIFIED,StuckPlayerException.STUCK_PLAYING_NOT_ENDING))
        assertNull(neroEngineFault(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,null))
        assertNull(neroEngineFault(PlaybackException.ERROR_CODE_DECODING_FAILED,null))
    }
    @Test fun oneEngineRetryRequiresActualPlaybackAndPreservesPauses(){
        val budget=NeroEngineRecoveryBudget()
        val fault=neroEngineFault(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,null)
        assertFalse(budget.claim(a,false,true,false,false,fault))
        assertFalse(budget.claim(a,true,false,false,false,fault))
        assertFalse(budget.claim(a,true,true,true,false,fault))
        assertFalse(budget.claim(a,true,true,false,true,fault))
        assertFalse(budget.claim(a,true,true,false,false,null))
        assertTrue(budget.claim(a,true,true,false,false,fault))
        assertFalse(budget.claim(a,true,true,false,false,fault))
        assertTrue(budget.claim(b,true,true,false,false,fault))
    }
    @Test fun capturesFocusAndEngineFailureWithoutLosingEvidenceAfterResume(){
        val m=NeroInterruptionMeter()
        m.sample(a,true,true,true,false,false,2000L)
        assertEquals(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
            m.suppress(a,Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,2500L)?.suppression)
        m.sample(a,false,false,true,false,true,2500L)
        m.sample(a,false,true,true,false,false,3000L)
        assertEquals("falha da saída de áudio",m.failure(a,"falha da saída de áudio")?.fault)
        assertEquals("falha da saída de áudio",m.sample(a,false,true,true,false,false,4000L)?.fault)
        assertNull(m.sample(b,true,true,true,false,false,0))
    }
    @Test fun pauseOriginIsScopedRecentAndConsumed(){
        NeroPauseOrigin.clear()
        NeroPauseOrigin.record(a,100L,true)
        assertEquals("NERO",NeroPauseOrigin.take(a,200L))
        assertNull(NeroPauseOrigin.take(a,250L))
        NeroPauseOrigin.record(a,300L,false)
        assertNull(NeroPauseOrigin.take(b,400L))
        NeroPauseOrigin.record(a,500L,false)
        assertNull(NeroPauseOrigin.take(a,2000L))
        NeroPauseOrigin.record(a,3000L,false)
        assertEquals("controle externo",NeroPauseOrigin.take(a,3100L))
    }
}
