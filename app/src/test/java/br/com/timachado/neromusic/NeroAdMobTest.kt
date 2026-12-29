package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroAdMobTest{
    @Test fun onlyAllFourConditionsPermitAds(){
        for(enabled in listOf(false,true))for(free in listOf(false,true))
            for(consent in listOf(false,true))for(initialized in listOf(false,true))
                assertEquals(enabled&&free&&consent&&initialized,neroExternalAdAllowed(enabled,free,consent,initialized))
    }
}
