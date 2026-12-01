package br.com.timachado.neromusic

import org.junit.Assert.assertEquals
import androidx.compose.ui.geometry.Offset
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
    @Test fun pausedLayerFollowsFingerOnDominantAxis(){
        assertEquals(Offset(90f,0f),neroMiniPlayerVisualOffset(Offset(90f,10f),true))
        assertEquals(Offset(0f,90f),neroMiniPlayerVisualOffset(Offset(10f,90f),true))
        assertEquals(Offset(-90f,0f),neroMiniPlayerVisualOffset(Offset(-90f,10f),true))
    }
    @Test fun activeLayerResistsInsteadOfSlidingAway(){
        assertEquals(Offset(16f,0f),neroMiniPlayerVisualOffset(Offset(100f,10f),false))
        assertEquals(Offset(0f,16f),neroMiniPlayerVisualOffset(Offset(10f,100f),false))
    }
    @Test fun dismissalTargetFullyExitsMeasuredBounds(){
        assertEquals(Offset(400f,0f),neroMiniPlayerExitOffset(Offset(80f,10f),400f,72f))
        assertEquals(Offset(-400f,0f),neroMiniPlayerExitOffset(Offset(-80f,10f),400f,72f))
        assertEquals(Offset(0f,90f),neroMiniPlayerExitOffset(Offset(10f,90f),400f,72f))
    }
    @Test fun upwardOpensRegardlessOfPauseAndShortDragDoesNothing(){
        for(allowed in listOf(true,false)){
            assertEquals(NeroMiniPlayerGesture.OPEN,neroMiniPlayerGestureAction(10f,-90f,72f,allowed))
            assertEquals(NeroMiniPlayerGesture.NONE,neroMiniPlayerGestureAction(40f,20f,72f,allowed))
        }
    }
}
