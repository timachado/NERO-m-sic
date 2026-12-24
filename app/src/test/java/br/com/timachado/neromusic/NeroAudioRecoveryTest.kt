package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test
import androidx.media3.common.PlaybackException

class NeroAudioRecoveryTest {
    @Test fun unknownHttpCodeIsNotDuplicatedOrInvented(){
        val message=neroAudioReason(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,null,false,false)
        assertEquals(1,"Media3 2004".toRegex().findAll(message).count())
        assertFalse(message.contains("HTTP 403"))
    }
    @Test fun sameFailedSelectionRetainsActualHttpEvidenceUntilRecovery(){
        NeroAudioReport.clear()
        try{
            NeroAudioReport.record("same",2004,403,listOf(Exception("private")),index=2)
            NeroAudioReport.retain("same",2,2004,true)
            assertTrue(requireNotNull(NeroAudioReport.message("same",2004)).contains("HTTP 403"))
            assertEquals(1,"Media3 2004".toRegex().findAll(requireNotNull(NeroAudioReport.message("same",2004))).count())
            NeroAudioReport.retain("same",3,2004,true)
            assertNull(NeroAudioReport.current.value)
            NeroAudioReport.record("same",2004,403,emptyList(),index=2)
            NeroAudioReport.retain("same",2,null,false)
            assertNull(NeroAudioReport.current.value)
        }finally{NeroAudioReport.clear()}
    }
    @Test fun recoveryRequiresSameSelectionAndIntent(){
        assertTrue(neroCanRecoverAudio(true,true,true,true,false,false))
        assertFalse(neroCanRecoverAudio(false,true,true,true,false,false))
        assertFalse(neroCanRecoverAudio(true,false,true,true,false,false))
        assertFalse(neroCanRecoverAudio(true,true,false,true,false,false))
        assertFalse(neroCanRecoverAudio(true,true,true,false,false,false))
        assertFalse(neroCanRecoverAudio(true,true,true,true,true,false))
        assertFalse(neroCanRecoverAudio(true,true,true,true,false,true))
    }
    @Test fun cacheDoesNotFollowNetworkChanges(){
        val key=neroAudioAddressKey("a",false,11)
        assertNotEquals(key,neroAudioAddressKey("a",false,12))
        assertNotEquals(key,neroAudioAddressKey("a",true,11))
        assertNotEquals(key,neroAudioAddressKey("b",false,11))
    }
    @Test fun errorReportUsesOnlySafeDetails(){
        NeroAudioReport.record("a",2004,403,listOf(Exception("sensitive")))
        val result=requireNotNull(NeroAudioReport.message("a",2004))
        assertTrue(result.contains("HTTP 403"))
        assertFalse(result.contains("sensitive"))
        assertNull(NeroAudioReport.message("b",2004))
        NeroAudioReport.clear()
        assertNull(NeroAudioReport.message("a",2004))
    }
    @Test fun noPrivateSourceDetails(){
        val cause=NeroNoAudioStream()
        val chain=listOf(NeroAudioResolveFailure(cause),cause)
        assertTrue(neroSourceDetail(chain).contains("Sem formato"))
        assertTrue(neroAudioReason(2004,403,false,false).contains("Media3 2004"))
        assertEquals("",neroSourceDetail(listOf(Exception("hidden"))))
    }
    @Test fun onlyStableSameTrackRenewsRetry(){
        val budget=NeroAudioRetryBudget()
        val a=NeroAudioSelection("a",0)
        fun retry()=budget.tryUse(a,PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,null,true,false,true)
        assertTrue(retry())
        budget.recovered(NeroAudioSelection("b",1))
        assertFalse(retry())
        budget.recovered(a)
        assertTrue(retry())
        assertFalse(retry())
    }
}
