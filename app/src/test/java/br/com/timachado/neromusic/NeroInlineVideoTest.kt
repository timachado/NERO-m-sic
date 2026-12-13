package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroInlineVideoTest{
    @Test fun localHtmlUsesOfficialIframeAndValidatedId(){
        val html=neroInlineVideoHtml("abcdefghijk")!!
        assertTrue(html.contains("https://www.youtube.com/iframe_api"))
        assertTrue(html.contains("videoId:'abcdefghijk'"))
        assertTrue(html.contains("autoplay:0"))
        assertTrue(html.contains("origin:location.origin"))
        assertTrue(html.contains("onError"))
        assertTrue(html.contains("onAutoplayBlocked"))
        assertTrue(html.contains("startWhenVisible(e.target)"))
        assertTrue(html.contains("intersectionRatio>0.5"))
        assertTrue(html.contains("player.playVideo()"))
        assertTrue(html.contains("visibilityObserver.disconnect()"))
        assertNull(neroInlineVideoHtml("abcdefghijk<script>"))
        assertNull(neroInlineVideoHtml("https://example.org"))
    }
}
