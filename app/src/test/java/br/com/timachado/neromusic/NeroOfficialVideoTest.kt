package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroOfficialVideoTest{
    @Test fun onlyValidatedYoutubeIdsReachOfficialEmbed(){
        assertEquals("abcdefghijk",neroOfficialVideoId("youtube:abcdefghijk"))
        assertNull(neroOfficialVideoId("local:abcdefghijk"))
        assertNull(neroOfficialVideoId("youtube:abcdefghijk?x=1"))
        assertNull(neroOfficialVideoUrl("https://other.example/"))
        assertEquals("https://www.youtube.com/embed/abcdefghijk?autoplay=0&controls=1&playsinline=1&fs=0",neroOfficialVideoUrl("abcdefghijk"))
        assertEquals("https://br.com.timachado.neromusic",neroOfficialReferer("br.com.timachado.neromusic"))
    }
}
