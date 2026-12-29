package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroEmbeddedVideoTest {
    @Test fun videoIdIsValidatedBeforeEmbedding(){
        assertNull(neroEmbeddedVideoHtml("invalid"))
        assertNull(neroEmbeddedVideoHtml("x';alert(1)"))
        assertNotNull(neroEmbeddedVideoHtml("AbCdEf123_-"))
    }
    @Test fun startsOnlyWhenVisibleAndRetainsOfficialControls(){
        val html=requireNotNull(neroEmbeddedVideoHtml("AbCdEf123_-"))
        assertTrue(html.contains("https://www.youtube.com/iframe_api"))
        assertTrue(html.contains("videoId:'AbCdEf123_-'"))
        assertTrue(html.contains("controls:1,playsinline:1"))
        assertTrue(html.contains("onReady:function(e){startWhenVisible(e.target);}"))
        assertTrue(html.contains("player.playVideo()"))
        assertTrue(html.contains("!visible||document.visibilityState!=='visible'"))
        assertTrue(html.contains("onAutoplayBlocked"))
        assertFalse(html.contains("location.href"))
    }
    @Test fun videoStartsAtCurrentAudioPosition(){
        assertEquals(22L,neroEmbeddedVideoStartSeconds(22_499L))
        assertEquals(0L,neroEmbeddedVideoStartSeconds(-100L))
        assertEquals(Int.MAX_VALUE.toLong(),neroEmbeddedVideoStartSeconds(Long.MAX_VALUE))
        val html=requireNotNull(neroEmbeddedVideoHtml("AbCdEf123_-",22_499L))
        assertTrue(html.contains("playsinline:1,start:22,origin:location.origin"))
    }
    @Test fun nativeControlsUseOfficialPlayerApiWithoutBridge(){
        val html=requireNotNull(neroEmbeddedVideoHtml("AbCdEf123_-",22_000L))
        assertTrue(html.contains("officialPlayer.getCurrentTime()"))
        assertTrue(html.contains("officialPlayer.getDuration()"))
        assertTrue(html.contains("officialPlayer.getPlayerState()"))
        assertTrue(html.contains("officialPlayer.pauseVideo()"))
        assertTrue(html.contains("officialPlayer.seekTo(seconds,true)"))
    }

}
