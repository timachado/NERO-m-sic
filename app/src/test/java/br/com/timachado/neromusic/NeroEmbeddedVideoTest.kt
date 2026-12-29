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
}
