package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroHybridAdsTest {
    @Test fun directCampaignsUseOnlyFreeHomeAndSearch(){
        for(destination in 0..6){
            assertEquals(destination in setOf(1,3),neroDirectFeedAllowed(true,destination))
            assertFalse(neroDirectFeedAllowed(false,destination))
        }
    }
    @Test fun adMobFirstAndExactlyOneFeedCard(){
        for(free in listOf(false,true))for(pending in listOf(false,true))for(loaded in listOf(false,true))
            assertEquals(free&&!pending&&!loaded,neroDirectFallbackAllowed(free,pending,loaded))
    }
    @Test fun validatedAdvertiserLinks(){
        assertEquals("https://example.com/oferta",neroSponsorUrl("https://example.com/oferta"))
        assertEquals("https://example.com:443/",neroSponsorUrl("https://example.com:443/"))
        for(url in listOf("http://example.com","javascript:alert(1)","intent://example.com","https://localhost","https://127.0.0.1","https://example.com:444","https://example.com@evil.com","https://example.com/a b","https://example..com",""))
            assertNull(url,neroSponsorUrl(url))
    }
}
