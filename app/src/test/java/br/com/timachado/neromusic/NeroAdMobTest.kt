package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroAdMobTest{
    @Test fun onlyAllFourConditionsPermitAds(){
        for(enabled in listOf(false,true))for(free in listOf(false,true))
            for(consent in listOf(false,true))for(initialized in listOf(false,true))
                assertEquals(enabled&&free&&consent&&initialized,neroExternalAdAllowed(enabled,free,consent,initialized))
    }
    @Test fun interstitialOnlyOnSafeDestinationAndWhileIdle(){
        for(destination in 0..5)for(eligible in listOf(false,true))for(idle in listOf(false,true))for(surface in listOf(false,true)){
            assertEquals(eligible&&idle&&surface&&destination in setOf(0,3),neroInterstitialAllowed(eligible,idle,surface,destination))
        }
    }
}
