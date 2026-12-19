package br.com.timachado.neromusic

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.media3.common.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal fun neroHomeRecommendations(groups:List<List<NativeMusicHit>>,seeds:List<String>,excluded:Set<String>,hidden:Set<String>):List<NativeMusicHit>{
    val allowed=seeds.map(::nativeArtistKey).toSet()
    return interleaveNeroMix(groups.map{group->group.filter{nativeArtistKey(it.artist) in allowed}},excluded,hidden,limit=12)
}
// In-memory metadata cache only; owner and history permission form part of key.
// No background work, mailbox access, account identifiers sent to providers, or new services.
private object NeroHomeRecommendationCache{
    data class Key(val uid:String,val seeds:List<String>,val history:Boolean,val duration:Boolean)
    data class Entry(val at:Long,val groups:List<List<NativeMusicHit>>)
    private val entries=LinkedHashMap<Key,Entry>(8,.75f,true)
    @Synchronized fun get(key:Key):Entry?=entries[key]?.takeIf{SystemClock.elapsedRealtime()-it.at in 0..21600000L}
    @Synchronized fun put(key:Key,groups:List<List<NativeMusicHit>>){
        entries[key]=Entry(SystemClock.elapsedRealtime(),groups)
        while(entries.size>8)entries.remove(entries.keys.first())
    }
}
@Composable internal fun NeroHomeRecommendations(uid:String,seeds:List<String>,excluded:Set<String>,hidden:Set<String>,history:Boolean,duration:Boolean,canPlay:Boolean,onQueue:(List<MediaItem>,Int)->Unit,saved:List<NativeMusicHit>,day:Long){
    if(seeds.isEmpty())return
    val cacheKey=remember(uid,seeds,history,duration){NeroHomeRecommendationCache.Key(uid,seeds,history,duration)}
    // Key the entire state, so a changed account or disabled history cannot show stale results.
    key(cacheKey){
        var groups by remember{mutableStateOf(NeroHomeRecommendationCache.get(cacheKey)?.groups.orEmpty())}
        var busy by remember{mutableStateOf(false)}
        var failed by remember{mutableStateOf(false)}
        var request by remember{mutableIntStateOf(0)}
        var automaticRefresh by remember{mutableIntStateOf(0)}
        fun active()=NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==uid
        LaunchedEffect(cacheKey){
            while(true){
                val cached=NeroHomeRecommendationCache.get(cacheKey)
                val remaining=if(cached==null)21600000L else (21600000L-(SystemClock.elapsedRealtime()-cached.at)).coerceAtLeast(1000L)
                delay(remaining)
                if(active()&&NeroHomeRecommendationCache.get(cacheKey)==null&&!busy)automaticRefresh++
            }
        }
        LaunchedEffect(cacheKey,request,automaticRefresh){
            if(request==0&&automaticRefresh==0&&NeroHomeRecommendationCache.get(cacheKey)!=null)return@LaunchedEffect
            busy=true;failed=false
            try{
                // Debounce rapid changes to listening rank and bound to four artist searches.
                delay(1200)
                val found=mutableListOf<List<NativeMusicHit>>()
                for(artist in seeds.take(4)){
                    if(!active())return@LaunchedEffect
                    try{found+=NativeMusicCatalog.search(artist).take(20)}
                    catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
                }
                if(!active())return@LaunchedEffect
                groups=found
                if(found.isNotEmpty())NeroHomeRecommendationCache.put(cacheKey,found)
            }finally{busy=false}
        }
        val tracks=remember(groups,seeds,excluded,hidden){neroHomeRecommendations(groups,seeds,excluded,hidden)}
        NeroVibeShelf(saved,tracks,hidden,day,canPlay){queue,index->if(active())onQueue(queue,index)}
        Text("Recomendado para você",fontWeight=FontWeight.Bold)
        Text("Com base nos artistas que você ouve e salva. A busca consulta somente nomes de artistas.",style=MaterialTheme.typography.bodySmall)
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(tracks.isNotEmpty())OnlineDiscoveryRow(tracks,canPlay){queue,index->if(active())onQueue(queue,index)}
        else if(!busy)Text(if(failed)"Catálogo temporariamente indisponível." else "Nenhuma faixa nova encontrada para estas preferências.",style=MaterialTheme.typography.bodySmall)
        TextButton(enabled=!busy,onClick={if(active())request++}){Text("Atualizar recomendações")}
    }
}
