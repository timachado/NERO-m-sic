package br.com.timachado.neromusic

import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import org.junit.Assert.*
import org.junit.Test

class NeroStreamingStabilityTest {
    private val a=NeroHandoffTarget("local:first",0)
    private val b=NeroHandoffTarget("local:second",1)
    @Test fun streamingReserveIsBoundedAndRebufferUsesLargerReserve(){
        val p=NeroStreamingReserve
        assertTrue(p.maxMs>=p.minMs&&p.minMs>=p.rebufferMs&&p.rebufferMs>p.startMs)
        assertTrue(p.maxMs<=90000)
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
        assertNull(m.sample(a,false,true,true,false,false,31000))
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
}
