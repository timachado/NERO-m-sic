package br.com.timachado.neromusic

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray

// Move relative to the target's original index, preserving all other items.
internal fun <T> neroMoveOrder(ids:List<T>,from:T,to:T):List<T>{
    val start=ids.indexOf(from);val end=ids.indexOf(to)
    if(start<0||end<0||start==end)return ids
    return ids.toMutableList().apply{add(end,removeAt(start))}
}
internal fun neroMergeManualOrder(stored:List<String>,current:List<String>):List<String>{
    val valid=current.toSet()
    return (stored.filter{it in valid}+current).distinct()
}
internal fun neroOrderScope(section:String,uid:String?):String =
    section+":"+(uid?.let{NeroAccountLibraryStore.fileName(it)}?:"guest")

internal class NeroManualOrder(private val context:Context,private val section:String,private val owner:String?){
    private val prefs=context.getSharedPreferences("nero_manual_order_v1",Context.MODE_PRIVATE)
    private val key=neroOrderScope(section,owner)
    var stored by mutableStateOf(runCatching{
        val array=JSONArray(prefs.getString(key,"[]"))
        require(array.length()<=50000)
        (0 until array.length()).map{array.getString(it)}
    }.getOrDefault(emptyList()))
        private set
    fun ids(current:List<String>)=neroMergeManualOrder(stored,current)
    fun move(current:List<String>,from:String,to:String){
        if(!NeroSupabase.identityReady.value||NeroSupabase.activeUid.value!=owner)return
        val old=ids(current);val next=neroMoveOrder(old,from,to)
        if(next==old||next.size>50000)return
        prefs.edit().putString(key,JSONArray(next).toString()).apply()
        stored=next
    }
}
@Composable internal fun rememberNeroManualOrder(section:String):NeroManualOrder{
    val context=LocalContext.current
    val uid by NeroSupabase.activeUid.collectAsState()
    return remember(context,section,uid){NeroManualOrder(context.applicationContext,section,uid)}
}

internal class NeroReorderState{
    var source by mutableStateOf<String?>(null)
        private set
    var target by mutableStateOf<String?>(null)
        private set
    var fingerY by mutableFloatStateOf(0f)
        private set
    fun start(key:String,y:Float){source=key;target=key;fingerY=y}
    fun drag(delta:Float){if(source!=null)fingerY+=delta}
    fun update(list:LazyListState,keys:List<String>){
        if(source==null)return
        val layout=list.layoutInfo
        val y=fingerY+layout.viewportStartOffset
        val valid=keys.toHashSet()
        val visible=layout.visibleItemsInfo.filter{it.key is String&&it.key in valid}
        target=visible.minByOrNull{kotlin.math.abs(y-(it.offset+it.size/2f))}?.key as? String ?: target
    }
    fun cancel(){source=null;target=null;fingerY=0f}
    fun finish(move:(String,String)->Unit){
        val a=source;val b=target;cancel()
        if(a!=null&&b!=null&&a!=b)move(a,b)
    }
}
@Composable internal fun rememberNeroReorderState()=remember{NeroReorderState()}

// A single stable parent detector works across virtualized rows, including auto-scroll.
// Normal taps and pre-long-press scrolling remain with the existing row/list handlers.
@Composable internal fun Modifier.neroReorderGesture(list:LazyListState,state:NeroReorderState,keys:List<String>,enabled:Boolean=true,onMove:(String,String)->Unit):Modifier{
    val latestMove by rememberUpdatedState(onMove)
    val haptics=LocalHapticFeedback.current
    val density=LocalDensity.current
    val edge=with(density){64.dp.toPx()}
    val maxStep=with(density){18.dp.toPx()}
    val active=state.source!=null
    LaunchedEffect(list,state,active,keys,enabled){
        if(!active||!enabled)return@LaunchedEffect
        while(state.source!=null){
            val layout=list.layoutInfo
            val height=(layout.viewportEndOffset-layout.viewportStartOffset).toFloat()
            val y=state.fingerY
            val delta=when{
                y<edge->-maxStep*((edge-y)/edge).coerceIn(0f,1f)
                y>height-edge->maxStep*((y-height+edge)/edge).coerceIn(0f,1f)
                else->0f
            }
            if(delta!=0f){list.scrollBy(delta);state.update(list,keys)}
            delay(16)
        }
    }
    return pointerInput(list,state,keys,enabled){
        if(!enabled||keys.size<2)return@pointerInput
        val valid=keys.toHashSet()
        try{
            detectDragGesturesAfterLongPress(
                onDragStart={point->
                    val layout=list.layoutInfo
                    val y=point.y+layout.viewportStartOffset
                    val row=layout.visibleItemsInfo.firstOrNull{it.key is String&&it.key in valid&&y>=it.offset&&y<it.offset+it.size}
                    val key=row?.key as? String
                    if(key!=null){state.start(key,point.y);haptics.performHapticFeedback(HapticFeedbackType.LongPress)}
                },
                onDrag={change,amount->
                    if(state.source!=null){change.consume();state.drag(amount.y);state.update(list,keys)}
                },
                onDragEnd={state.finish(latestMove)},
                onDragCancel={state.cancel()}
            )
        }finally{state.cancel()}
    }
}
@Composable internal fun Modifier.neroReorderRow(state:NeroReorderState,id:String,keys:List<String>,enabled:Boolean=true,onMove:(String,String)->Unit):Modifier{
    val index=keys.indexOf(id)
    val shape=RoundedCornerShape(10.dp)
    val highlight=when(id){state.source->background(MaterialTheme.colorScheme.primaryContainer,shape).border(1.dp,MaterialTheme.colorScheme.primary,shape);state.target->border(2.dp,MaterialTheme.colorScheme.secondary,shape);else->this}
    if(!enabled||index<0)return highlight
    return highlight.semantics{
        customActions=buildList{
            if(index>0)add(CustomAccessibilityAction("Mover para cima"){onMove(id,keys[index-1]);true})
            if(index<keys.lastIndex)add(CustomAccessibilityAction("Mover para baixo"){onMove(id,keys[index+1]);true})
        }
    }
}
@Composable internal fun NeroReorderHint(count:Int,state:NeroReorderState){
    if(count>1)Text(if(state.source!=null)"Solte para confirmar a nova posição" else "Segure uma música e arraste para organizar.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
}
