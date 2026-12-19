package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroStageTest {
    @Test fun orientationAndNarrowWindows(){
        assertFalse(neroStageWide(360f,780f))
        assertTrue(neroStageWide(780f,360f))
        assertFalse(neroStageWide(480f,320f))
        assertFalse(neroStageWide(650f,640f))
    }
    @Test fun safeProgressDuringTrackChanges(){
        assertEquals(0f,neroStageProgress(5000,-1),0f)
        assertEquals(0f,neroStageProgress(-1,10000),0f)
        assertEquals(0.5f,neroStageProgress(5000,10000),0f)
        assertEquals(1f,neroStageProgress(15000,10000),0f)
    }
}
