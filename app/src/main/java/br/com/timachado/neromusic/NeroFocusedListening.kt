package br.com.timachado.neromusic

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.media3.common.MediaItem
import kotlinx.coroutines.flow.first

// Display-only stability: the underlying 30-day listening ranking is untouched.
// Freeze the visible membership/order while the same eligible track is current;
// remove no-longer-eligible/hidden rows immediately, then fill from the real rank.
internal fun neroFocusedListeningRows(ranked:List<NativeMusicHit>,previous:List<String>,currentId:String?,limit:Int=10):List<NativeMusicHit>{
    if(limit<=0)return emptyList()
    val unique=ranked.distinctBy{it.id}
    val byId=unique.associateBy{it.id}
    val current=currentId?.let{byId[it]}?:return unique.take(limit)
    val stable=(previous.mapNotNull{byId[it]}+unique).distinctBy{it.id}.take(limit)
    return if(stable.any{it.id==current.id})stable else stable.take(limit-1)+current
}
@Composable
internal fun NeroFocusedListeningRow(ranked:List<NativeMusicHit>,canPlay:Boolean,onQueue:(List<MediaItem>,Int)->Unit){
    val now=LocalNeroNowPlaying.current
    val currentId=now.id.takeIf{it.startsWith("youtube:")}?.let(::recommendationId)
    val state=rememberLazyListState()
    var prior by remember(currentId){mutableStateOf(emptyList<String>())}
    val rows=neroFocusedListeningRows(ranked,prior,currentId)
    val ids=rows.map{it.id}
    val eligible=currentId!=null&&currentId in ids
    SideEffect{
        val next=if(eligible)ids else emptyList()
        if(prior!=next)prior=next
    }
    val latestRows by rememberUpdatedState(rows)
    // One focus action per track/eligibility change, not per replay sample.
    // Already-visible cards stay in place; never cancel a manual scroll.
    LaunchedEffect(currentId,eligible){
        if(!eligible)return@LaunchedEffect
        snapshotFlow{state.layoutInfo.totalItemsCount}.first{it>0}
        withFrameNanos{}
        val index=latestRows.indexOfFirst{it.id==currentId}
        if(index<0||state.isScrollInProgress)return@LaunchedEffect
        val layout=state.layoutInfo
        val visible=layout.visibleItemsInfo.any{it.key==currentId&&it.offset>=layout.viewportStartOffset&&it.offset+it.size<=layout.viewportEndOffset}
        if(!visible)state.animateScrollToItem(index)
    }
    NeroDiscoveryCards(rows,canPlay,state,onQueue)
}
