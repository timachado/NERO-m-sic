package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroIdentifyAutoSearchTest {
    private val match=NeroIdentifyResult.Match(NeroIdentifyMatch("Música","Artista","Álbum"))
    @Test fun successfulMatchUsesTitleAndArtist(){
        assertEquals("Música Artista",neroIdentifyAutoSearchQuery(match,"owner","owner",true,true))
    }
    @Test fun onlyMatchCanNavigate(){
        for(result in listOf(NeroIdentifyResult.NoMatch,NeroIdentifyResult.Restricted,NeroIdentifyResult.Limit,NeroIdentifyResult.Unavailable))
            assertNull(neroIdentifyAutoSearchQuery(result,"owner","owner",true,true))
    }
    @Test fun accountSwitchOrBackgroundPreventsNavigation(){
        assertNull(neroIdentifyAutoSearchQuery(match,"owner","other",true,true))
        assertNull(neroIdentifyAutoSearchQuery(match,"owner",null,true,true))
        assertNull(neroIdentifyAutoSearchQuery(match,"owner","owner",false,true))
        assertNull(neroIdentifyAutoSearchQuery(match,"owner","owner",true,false))
    }
}
