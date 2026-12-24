package br.com.timachado.neromusic
import androidx.media3.common.PlaybackException
import org.junit.Assert.*
import org.junit.Test
class NeroVideoDiagnosticsTest{
    @Test fun deniedAccessUsesHttpEvidenceNotFormatGuess(){
        assertEquals(NeroVideoFailure.HTTP,neroVideoFailure(2004,true,403,false))
        val d=NeroVideoDiagnostic("private",0,NeroVideoFailure.HTTP,2004,403)
        assertEquals("A fonte recusou o acesso ao vídeo.",d.label)
        assertFalse(d.label.contains("private"))
    }
    @Test fun classifyActualEvidence(){
        assertEquals(NeroVideoFailure.FORMAT,neroVideoFailure(2000,true,null,false))
        assertEquals(NeroVideoFailure.HTTP,neroVideoFailure(2004,false,403,false))
        assertEquals(NeroVideoFailure.NETWORK,neroVideoFailure(2002,false,null,true))
        assertEquals(NeroVideoFailure.DECODER,neroVideoFailure(4003,false,null,false))
        assertEquals(NeroVideoFailure.SOURCE,neroVideoFailure(2000,false,null,false))
    }
    @Test fun reportNeverContainsMediaIdentifier(){
        val d=NeroVideoDiagnostic("youtube:private-test",0,NeroVideoFailure.HTTP,PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,403)
        assertEquals("VIDEO_HTTP / Media3 2004 / HTTP 403",d.report)
        assertFalse(d.report.contains("private-test"))
    }
}
