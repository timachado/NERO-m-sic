package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroNativeFeedAdsTest {
    private val unit="ca-app-pub-3940256099942544/2247696110"
    @Test fun onlyHomeAndSearchEligible(){
        for(destination in 0..6)assertEquals(destination in setOf(1,3),neroNativeFeedAllowed(true,destination,unit))
    }
    @Test fun membershipOrConsentNotEligible(){
        for(destination in listOf(1,3))assertFalse(neroNativeFeedAllowed(false,destination,unit))
    }
    @Test fun unconfiguredNativeUnitDisablesFeed(){
        for(id in listOf("","  "))assertFalse(neroNativeFeedAllowed(true,3,id))
    }
}
