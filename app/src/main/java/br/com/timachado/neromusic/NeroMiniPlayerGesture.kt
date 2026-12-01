package br.com.timachado.neromusic

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal enum class NeroMiniPlayerGesture { NONE, OPEN, DISMISS }

internal fun neroMiniPlayerGestureAction(dx:Float,dy:Float,threshold:Float,canDismiss:Boolean):NeroMiniPlayerGesture =
    when {
        abs(dy)>abs(dx) && dy<=-threshold -> NeroMiniPlayerGesture.OPEN
        canDismiss && ((abs(dx)>=abs(dy)&&abs(dx)>=threshold)||(dy>abs(dx)&&dy>=threshold)) -> NeroMiniPlayerGesture.DISMISS
        else -> NeroMiniPlayerGesture.NONE
    }

// Keep the moving artwork and controls on one dominant axis; resist disallowed drags.
internal fun neroMiniPlayerVisualOffset(delta:Offset,canDismiss:Boolean):Offset =
    if(abs(delta.x)>=abs(delta.y))Offset(delta.x*(if(canDismiss)1f else .16f),0f)
    else Offset(0f,delta.y*(if(delta.y>=0f&&canDismiss)1f else .16f))

internal fun neroMiniPlayerExitOffset(delta:Offset,width:Float,height:Float):Offset =
    if(abs(delta.x)>=abs(delta.y))
        Offset(if(delta.x<0f)-width.coerceAtLeast(abs(delta.x)) else width.coerceAtLeast(abs(delta.x)),0f)
    else Offset(0f,height.coerceAtLeast(delta.y))

// Keep pointer coordinates stationary while the child layer follows the finger.
// Dismiss only after the slide finishes and the live controller revalidates playback.
@Composable
internal fun NeroAnimatedMiniPlayer(mediaId:String,visible:Boolean,canDismiss:Boolean,onDismiss:()->Boolean,onOpen:()->Unit,content:@Composable ()->Unit){
    val dismiss=rememberUpdatedState(onDismiss)
    val open=rememberUpdatedState(onOpen)
    val allowed=rememberUpdatedState(canDismiss)
    val shown=rememberUpdatedState(visible)
    val latestId=rememberUpdatedState(mediaId)
    val scope=rememberCoroutineScope()
    var motionJob by remember{mutableStateOf<Job?>(null)}
    var offset by remember(mediaId){mutableStateOf(Offset.Zero)}
    var opacity by remember(mediaId){mutableFloatStateOf(1f)}

    LaunchedEffect(mediaId,visible,canDismiss){
        if(visible){
            motionJob?.cancel()
            offset=Offset.Zero;opacity=1f
        }
    }

    fun settle(){
        motionJob?.cancel()
        val start=offset
        val startAlpha=opacity
        motionJob=scope.launch{
            animate(0f,1f,animationSpec=spring(dampingRatio=Spring.DampingRatioNoBouncy,stiffness=Spring.StiffnessMediumLow)){progress,_->
                val p=progress.coerceIn(0f,1f)
                offset=start*(1f-p)
                opacity=startAlpha+(1f-startAlpha)*p
            }
            offset=Offset.Zero;opacity=1f
        }
    }

    AnimatedVisibility(visible=visible,
        enter=expandVertically(animationSpec=tween(180),expandFrom=Alignment.Bottom)+fadeIn(tween(140)),
        exit=shrinkVertically(animationSpec=tween(150),shrinkTowards=Alignment.Bottom)){
        Box(Modifier.fillMaxWidth().clipToBounds()
            .then(if(canDismiss&&visible)Modifier.semantics{
                customActions=listOf(CustomAccessibilityAction("Fechar miniplayer"){dismiss.value()})
            }else Modifier)
            .pointerInput(mediaId,canDismiss,visible){
                if(!visible)return@pointerInput
                val gestureId=mediaId
                val threshold=72.dp.toPx()
                var delta=Offset.Zero
                detectDragGestures(
                    onDragStart={
                        motionJob?.cancel()
                        delta=Offset.Zero;offset=Offset.Zero;opacity=1f
                    },
                    onDragCancel={if(shown.value&&latestId.value==gestureId)settle()},
                    onDragEnd={
                        when(neroMiniPlayerGestureAction(delta.x,delta.y,threshold,allowed.value)){
                            NeroMiniPlayerGesture.OPEN->{offset=Offset.Zero;opacity=1f;open.value()}
                            NeroMiniPlayerGesture.DISMISS->{
                                motionJob?.cancel()
                                val from=offset
                                val alpha=opacity
                                val target=neroMiniPlayerExitOffset(delta,size.width.toFloat(),size.height.toFloat())
                                motionJob=scope.launch{
                                    animate(0f,1f,animationSpec=tween(200,easing=FastOutSlowInEasing)){progress,_->
                                        offset=from+(target-from)*progress
                                        opacity=alpha*(1f-progress)
                                    }
                                    if(latestId.value==gestureId&&shown.value&&allowed.value&&dismiss.value()){
                                        // Leave the translated layer hidden until the layout collapses.
                                    }else if(latestId.value==gestureId&&shown.value){settle()}
                                }
                            }
                            NeroMiniPlayerGesture.NONE->settle()
                        }
                    },
                    onDrag={change,amount->
                        change.consume()
                        delta+=amount
                        offset=neroMiniPlayerVisualOffset(delta,allowed.value)
                        val progress=if(abs(offset.x)>0f)abs(offset.x)/size.width.coerceAtLeast(1)
                            else offset.y.coerceAtLeast(0f)/size.height.coerceAtLeast(1)
                        opacity=if(allowed.value)(1f-.45f*progress.coerceIn(0f,1f)) else 1f
                    }
                )
            }){
            Box(Modifier.fillMaxWidth().graphicsLayer{
                translationX=offset.x
                translationY=offset.y
                alpha=opacity
            }){content()}
        }
    }
}
