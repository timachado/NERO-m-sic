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
        assertNull(neroInlineVideoHtml("abcdefghijk<script>"))
        assertNull(neroInlineVideoHtml("https://example.org"))
    }
}
