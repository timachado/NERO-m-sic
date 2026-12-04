package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroIncomingShareTest{
    @Test fun youtubeMusicAndShortLinks(){
        for(link in listOf("https://music.youtube.com/watch?v=abcdefghijk&si=private","https://youtu.be/abcdefghijk?si=private","https://www.youtube.com/shorts/abcdefghijk")){
            val share=parseNeroIncomingShare(link)
            assertEquals(NeroSharedProvider.YOUTUBE,share.provider)
            assertEquals("abcdefghijk",share.videoId)
            assertEquals("https://www.youtube.com/watch?v=abcdefghijk",share.canonicalUrl)
            assertEquals("",share.query)
        }
    }
    @Test fun spotifyStripsTracking(){
        val share=parseNeroIncomingShare("Minha música\nhttps://open.spotify.com/intl-pt/track/0123456789ABCDEFGHIJKL?si=private")
        assertEquals(NeroSharedProvider.SPOTIFY,share.provider)
        assertEquals("https://open.spotify.com/track/0123456789ABCDEFGHIJKL",share.canonicalUrl)
        assertEquals("Minha música",share.query)
    }
    @Test fun existingNeroShareWins(){
        val url="https://nero.example/s/abcdefghijk"
        val share=parseNeroIncomingShare("NERO "+url){if(it==url)"abcdefghijk" else null}
        assertEquals(url,share.neroLink)
    }
    @Test fun refusesUntrustedOrUnsupportedUrls(){
        for(link in listOf("https://open.spotify.com.evil.test/track/0123456789ABCDEFGHIJKL","https://music.youtube.com@evil.test/watch?v=abcdefghijk","https://music.youtube.com:444/watch?v=abcdefghijk","http://youtu.be/abcdefghijk","https://youtu.be/short","https://www.youtube.com/playlist?list=abc","https://open.spotify.com/playlist/0123456789ABCDEFGHIJKL")){
            val share=parseNeroIncomingShare(link)
            assertNull(share.provider);assertNull(share.canonicalUrl);assertTrue(share.unsupportedLink);assertEquals("",share.query)
        }
    }
    @Test fun boundsAndPlainText(){
        assertEquals("Música Artista",parseNeroIncomingShare("Música\nArtista").query)
        assertEquals(100,parseNeroIncomingShare("A".repeat(5000)).query.length)
        assertEquals("Título",neroSharedQuery("Título https://example.com/private"))
    }
}
