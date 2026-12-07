package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroHomeModeTest{
    @Test fun noGuestOrPersonalRecommendationsBeforeIdentityResolution(){
        assertEquals(NeroHomeMode.LOADING,neroHomeMode(false,null))
        assertEquals(NeroHomeMode.LOADING,neroHomeMode(false,"account-a"))
    }
    @Test fun loggedOutUsesOriginalHome(){
        assertEquals(NeroHomeMode.GUEST,neroHomeMode(true,null))
    }
    @Test fun bothAccountsUsePersonalHome(){
        assertEquals(NeroHomeMode.ACCOUNT,neroHomeMode(true,"account-a"))
        assertEquals(NeroHomeMode.ACCOUNT,neroHomeMode(true,"account-b"))
    }
}
