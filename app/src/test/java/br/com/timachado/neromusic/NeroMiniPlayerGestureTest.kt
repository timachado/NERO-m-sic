package br.com.timachado.neromusic

import org.junit.Assert.assertEquals
import org.junit.Test

class NeroMiniPlayerGestureTest {
    @Test fun pausedDismissesEitherSideOrDown(){
        for((x,y) in listOf(90f to 0f,-90f to 10f,10f to 90f))
            assertEquals(NeroMiniPlayerGesture.DISMISS,neroMiniPlayerGestureAction(x,y,72f,true))
    }
    @Test fun activeOrBufferingCannotDismiss(){
        for((x,y) in listOf(90f to 0f,-90f to 0f,0f to 90f))
            assertEquals(NeroMiniPlayerGesture.NONE,neroMiniPlayerGestureAction(x,y,72f,false))
    }
    @Test fun upwardOpensRegardlessOfPauseAndShortDragDoesNothing(){
        for(allowed in listOf(true,false)){
            assertEquals(NeroMiniPlayerGesture.OPEN,neroMiniPlayerGestureAction(10f,-90f,72f,allowed))
            assertEquals(NeroMiniPlayerGesture.NONE,neroMiniPlayerGestureAction(40f,20f,72f,allowed))
        }
    }
}
