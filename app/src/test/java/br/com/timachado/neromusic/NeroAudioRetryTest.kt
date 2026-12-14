package br.com.timachado.neromusic
import androidx.media3.common.PlaybackException
import org.junit.Assert.*
import org.junit.Test
class NeroAudioRetryTest{
    private val a=NeroAudioSelection("youtube:abcdefghijk",0)
    private val b=NeroAudioSelection("youtube:abcdefghijl",1)
    private val network=PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
    @Test fun oneRetryPerSelectedAudio(){
        val budget=NeroAudioRetryBudget()
        assertTrue(budget.tryUse(a,network,null,true,false,true))
        budget.select(a)
        assertFalse(budget.tryUse(a,network,null,true,false,true))
        assertTrue(budget.tryUse(b,network,null,true,false,true))
    }
    @Test fun noRecoveryWithoutPlayIntent(){
        val budget=NeroAudioRetryBudget()
        assertFalse(budget.tryUse(a,network,null,true,false,false))
        assertTrue(budget.tryUse(a,network,null,true,false,true))
    }
    @Test fun respectsPermanentErrors(){
        val http=PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        for(status in listOf(401,403,404,410,429))assertFalse(neroAudioLoadRetryable(http,status,true,false))
        assertTrue(neroAudioLoadRetryable(http,503,true,false))
        assertTrue(neroAudioLoadRetryable(http,408,true,false))
        assertFalse(neroAudioLoadRetryable(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,null,true,false))
        assertFalse(neroAudioLoadRetryable(network,null,true,true))
    }
    @Test fun sourceIoFailureCanRetryOnce(){
        assertTrue(neroAudioLoadRetryable(PlaybackException.ERROR_CODE_IO_UNSPECIFIED,null,true,false))
        assertFalse(neroAudioLoadRetryable(PlaybackException.ERROR_CODE_IO_UNSPECIFIED,null,false,false))
    }
}
