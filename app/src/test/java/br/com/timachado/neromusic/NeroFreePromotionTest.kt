package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroFreePromotionTest{
    @Test fun onlyKnownFreeOrGuestSeePromotions(){
        assertFalse(neroCanShowFreePromotion(false,null,null,false))
        assertTrue(neroCanShowFreePromotion(true,null,null,false))
        assertFalse(neroCanShowFreePromotion(true,"user",null,false))
        assertTrue(neroCanShowFreePromotion(true,"user",NeroSubscriptionPhase.FREE,false))
        assertTrue(neroCanShowFreePromotion(true,"user",NeroSubscriptionPhase.EXPIRED,false))
        for(phase in listOf(NeroSubscriptionPhase.ACTIVE,NeroSubscriptionPhase.TRIAL,NeroSubscriptionPhase.GRACE,NeroSubscriptionPhase.UNKNOWN)){
            assertFalse(neroCanShowFreePromotion(true,"user",phase,false))
        }
        assertFalse(neroCanShowFreePromotion(true,"user",NeroSubscriptionPhase.FREE,true))
    }
    @Test fun navigationMustBeEligibleAndActuallyChangeTab(){
        val c=NeroFreeAdCadence()
        repeat(10){assertFalse(c.navigation(false,true,100L));assertFalse(c.navigation(true,false,100L))}
        repeat(4){assertFalse(c.navigation(true,true,100L))}
        assertTrue(c.navigation(true,true,100L))
    }
    @Test fun eightMinuteCooldownAndTwoOfferLimit(){
        val c=NeroFreeAdCadence()
        repeat(4){assertFalse(c.navigation(true,true,100L))}
        assertTrue(c.navigation(true,true,100L))
        repeat(7){assertFalse(c.navigation(true,true,480099L))}
        assertTrue(c.navigation(true,true,480100L))
        repeat(10){assertFalse(c.navigation(true,true,2_000_000L))}
    }
}
