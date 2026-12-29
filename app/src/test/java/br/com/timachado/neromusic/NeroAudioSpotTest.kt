package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test

class NeroAudioSpotTest {
    @Test fun cadenceNeedsCompletionsAndCooldown(){
        val c=NeroAudioSpotCadence()
        assertFalse(c.claim(0L))
        c.complete();assertFalse(c.claim(10L))
        c.complete();assertTrue(c.claim(20L))
        assertFalse(c.claim(21L))
        repeat(3){c.complete()}
        assertFalse(c.claim(479_999L))
        assertTrue(c.claim(480_020L))
        c.reset();assertFalse(c.claim(500_000L))
    }
    @Test fun postrollUsesRealCurrentTrackAndDoesNotDoubleClaim(){
        val c=NeroAudioSpotCadence()
        assertFalse(c.claimForCurrentTrack(0L))
        c.complete()
        assertTrue(c.claimForCurrentTrack(20L))
        assertFalse(c.claimForCurrentTrack(21L))
        c.complete();c.complete()
        assertFalse(c.claimForCurrentTrack(479_999L))
        assertTrue(c.claimForCurrentTrack(480_020L))
        c.reset()
        assertFalse(c.claimForCurrentTrack(500_000L))
    }
    @Test fun videoAndAudioShareCooldown(){
        val c=NeroAudioSpotCadence()
        assertTrue(c.claimForCurrentVideo(100L))
        assertFalse(c.claimForCurrentVideo(101L))
        repeat(3){c.complete()}
        assertFalse(c.claimForCurrentTrack(480_099L))
        assertTrue(c.claimForCurrentTrack(480_100L))
        assertFalse(c.claimForCurrentVideo(480_101L))
        assertTrue(c.claimForCurrentVideo(960_100L))
    }
    @Test fun gateRespectsAccountPremiumAndUnknown(){
        val g=NeroAudioSpotGate()
        g.reset("a")
        assertFalse(g.allowed("a",true,false,100L))
        g.verify("a",NeroSubscriptionPhase.FREE,100L)
        assertTrue(g.allowed("a",true,false,101L))
        assertFalse(g.allowed("b",true,false,101L))
        assertFalse(g.allowed("a",false,false,101L))
        assertFalse(g.allowed("a",true,true,101L))
        assertFalse(g.allowed("a",true,false,60_101L))
        g.verify("a",NeroSubscriptionPhase.TRIAL,200L)
        assertFalse(g.allowed("a",true,false,201L))
        g.reset("b")
        g.verify("a",NeroSubscriptionPhase.FREE,200L)
        assertFalse(g.allowed("b",true,false,201L))
    }
}
