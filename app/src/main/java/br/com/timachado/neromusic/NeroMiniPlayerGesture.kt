package br.com.timachado.neromusic

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal enum class NeroMiniPlayerGesture { NONE, OPEN, DISMISS }

internal fun neroMiniPlayerGestureAction(dx:Float,dy:Float,threshold:Float,canDismiss:Boolean):NeroMiniPlayerGesture =
    when {
        abs(dy)>abs(dx) && dy<=-threshold -> NeroMiniPlayerGesture.OPEN
        canDismiss && ((abs(dx)>=abs(dy)&&abs(dx)>=threshold)||(dy>abs(dx)&&dy>=threshold)) -> NeroMiniPlayerGesture.DISMISS
        else -> NeroMiniPlayerGesture.NONE
    }

// Local UI dismissal only; do not mutate the queue, resume position or media session.
@Composable
internal fun Modifier.neroMiniPlayerGesture(mediaId:String,canDismiss:Boolean,onDismiss:()->Boolean,onOpen:()->Unit):Modifier{
    val dismiss=rememberUpdatedState(onDismiss)
    val open=rememberUpdatedState(onOpen)
    val allowed=rememberUpdatedState(canDismiss)
    return this.then(if(canDismiss)Modifier.semantics{
        customActions=listOf(CustomAccessibilityAction("Fechar miniplayer"){dismiss.value()})
    }else Modifier).pointerInput(mediaId,canDismiss){
        val threshold=72.dp.toPx()
        var delta=Offset.Zero
        detectDragGestures(
            onDragStart={delta=Offset.Zero},
            onDragCancel={delta=Offset.Zero},
            onDragEnd={
                when(neroMiniPlayerGestureAction(delta.x,delta.y,threshold,allowed.value)){
                    NeroMiniPlayerGesture.OPEN->open.value()
                    NeroMiniPlayerGesture.DISMISS->dismiss.value()
                    NeroMiniPlayerGesture.NONE->Unit
                }
                delta=Offset.Zero
            },
            onDrag={change,amount->change.consume();delta+=amount}
        )
    }
}
