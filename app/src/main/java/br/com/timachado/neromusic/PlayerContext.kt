package br.com.timachado.neromusic
import android.os.Bundle
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal data class PlaybackOrigin(val kind:String,val name:String,val id:String,val artist:String="",val cover:String?=null){
    val displayName:String get()=if(kind=="mix")displayMixLabel(name)else name
    val caption:String get()=when(kind){"album"->"Tocando do álbum";"playlist","local_playlist","imported","favorites"->"Tocando da playlist";"search"->"Tocando da pesquisa";"chart"->"Tocando das paradas";"artist"->"Tocando do artista";"related"->"Músicas relacionadas";else->"Reproduzindo"}
    fun album():NativeCollection?{
        if(kind!="album")return null
        val u=Uri.parse(id)
        if(u.scheme!="https"||u.host !in setOf("www.youtube.com","youtube.com","music.youtube.com","m.youtube.com")||u.getQueryParameter("list").isNullOrBlank())return null
        return NativeCollection(id,name,artist,cover,NativeCollectionKind.ALBUM)
    }
}
internal fun MediaItem.playbackOrigin():PlaybackOrigin?{
    val e=mediaMetadata.extras?:return null
    return PlaybackOrigin(e.getString("nero_origin_kind")?:return null,e.getString("nero_origin_name")?:return null,e.getString("nero_origin_id").orEmpty(),e.getString("nero_origin_artist").orEmpty(),e.getString("nero_origin_cover"))
}
internal fun List<MediaItem>.withOrigin(origin:PlaybackOrigin?):List<MediaItem>{
    if(origin==null)return this
    return map{item->
        val extras=Bundle(item.mediaMetadata.extras?:Bundle()).apply{
            putString("nero_origin_kind",origin.kind);putString("nero_origin_name",origin.name);putString("nero_origin_id",origin.id)
            putString("nero_origin_artist",origin.artist);putString("nero_origin_cover",origin.cover)
        }
        item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build()
    }
}
@Composable
internal fun PlayerLyricsPreview(mediaId:String,title:String,artist:String,position:Long,duration:Long,localUri:Uri?,onOpen:()->Unit){
    val context=LocalContext.current
    var lines by remember(mediaId,title,artist){mutableStateOf(emptyList<LyricLine>())}
    var busy by remember(mediaId){mutableStateOf(true)}
    LaunchedEffect(mediaId,title,artist,(duration+500L)/1000L){
        busy=true
        try{lines=playerPreviewLyrics(context,mediaId,title,artist,duration,localUri)}
        catch(e:CancellationException){throw e}catch(_:Exception){lines=emptyList()}
        finally{busy=false}
    }
    Card(colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceVariant),modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("Prévia da letra",fontWeight=FontWeight.Bold,fontSize=19.sp)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(lines.isEmpty()&&!busy)Text("Letra ainda indisponível.",color=MaterialTheme.colorScheme.onSurfaceVariant)
            val active=lines.indexOfLast{(it.at?:Long.MAX_VALUE)<=position}
            val start=if(active>=0)(active-1).coerceAtLeast(0) else 0
            lines.drop(start).take(4).forEachIndexed{i,line->Text(line.text,color=if(start+i==active)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold,fontSize=20.sp)}
            Button(onClick=onOpen){Text("Mostrar letra")}
        }
    }
}
// This fallback is scoped to explicit suggestions, not the autoplay/radio engine.
// For an unknown genre, use only exact artist credits rather than unrelated search hits.
internal fun playerRelatedArtistKey(value:String):String =
    genreKey(value).removeSuffix(" topic").removeSuffix(" oficial").removeSuffix(" official").trim()

internal fun playerRelatedFallback(seed:NativeMusicHit,rows:List<NativeMusicHit>,excluded:Set<String>,limit:Int=8):List<NativeMusicHit>{
    val artists=playerRelatedCredits(seed.artist)
    if(artists.isEmpty())return emptyList()
    val blocked=(excluded+seed.id).mapNotNull(::recommendationId).toSet()
    return rows.filter{it.title.isNotBlank()&&it.id !in blocked&&recommendationId(it.id)==it.id&&playerRelatedCredits(it.artist).any{credit->credit in artists}}
        .distinctBy{it.id}.take(limit.coerceIn(1,8))
}

// Keep named duos intact; only use explicit collaboration credits.
internal fun playerRelatedCredits(artist:String):Set<String> =
    (listOf(artist)+artistCreditParts(artist)).map(::playerRelatedArtistKey)
        .filter{it.length>=2&&it !in setOf("unknown","unknown artist","artista desconhecido")}.toSet()

internal fun playerRelatedQueries(artist:String):List<String> =
    artistCreditParts(artist).map{it.removeSuffix(" - Topic").trim().take(100)}
        .filter{it.length>=3&&playerRelatedCredits(it).isNotEmpty()}
        .distinctBy(::playerRelatedArtistKey).take(3)

private suspend fun loadPlayerRelated(seed:NativeMusicHit,excluded:Set<String>,onPartial:(List<NativeMusicHit>)->Unit):List<NativeMusicHit>{
    var rows=emptyList<NativeMusicHit>()
    // Use the exact artist searches first. Publish partial results as soon as available.
    for(query in playerRelatedQueries(seed.artist)){
        val found=try{withTimeoutOrNull(12000L){NativeMusicCatalog.search(query)}.orEmpty()}
            catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
        rows=(rows+playerRelatedFallback(seed,found,excluded+rows.map{it.id})).distinctBy{it.id}.take(8)
        onPartial(rows)
        if(rows.size>=8)return rows
    }
    val primary=try{withTimeoutOrNull(12000L){onlineRadio(seed,excluded+rows.map{it.id})}.orEmpty()}
        catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    return (rows+primary).distinctBy{it.id}.take(8)
}

private data class PlayerAlbum(val album:NativeCollection?,val songs:List<NativeMusicHit>)
@Composable
internal fun PlayerContextShelf(ref:OnlineRef?,artist:String,origin:PlaybackOrigin?,canPlay:Boolean,onAlbum:(NativeCollection)->Unit,onArtist:(String)->Unit,onQueue:(List<MediaItem>,Int)->Unit){
    val seed=ref?.let(::musicHitFromRef)
    val hidden=rememberHiddenSongs()
    var related by remember(ref?.id){mutableStateOf(emptyList<NativeMusicHit>())}
    var albumData by remember(ref?.id,origin){mutableStateOf(PlayerAlbum(null,emptyList()))}
    var busy by remember(ref?.id){mutableStateOf(true)}
    var reload by remember(ref?.id){mutableIntStateOf(0)}
    LaunchedEffect(ref?.id,reload){
        if(seed==null||!NativeMusicCatalog.enabled)return@LaunchedEffect
        busy=true
        try{related=loadPlayerRelated(seed,setOf(seed.id)){partial->if(partial.isNotEmpty())related=partial}}
        catch(e:CancellationException){throw e}catch(_:Exception){}
        finally{busy=false}
    }
    LaunchedEffect(ref?.id,origin,busy){
        if(seed==null||!NativeMusicCatalog.enabled||busy)return@LaunchedEffect
        // Album lookup is secondary and cannot clear the related results.
        try{
            withTimeoutOrNull(12000L){
                var matched=origin?.album()
                var tracks=emptyList<NativeMusicHit>()
                if(matched!=null)tracks=NativeMusicCatalog.albumTracks(matched)
                else for(candidate in NativeMusicCatalog.collections(seed.title+" "+seed.artist,NativeCollectionKind.ALBUM).take(3)){
                    val rows=try{NativeMusicCatalog.albumTracks(candidate)}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
                    if(rows.any{it.id==seed.id}){matched=candidate;tracks=rows;break}
                }
                albumData=PlayerAlbum(matched,tracks.filter{it.id!=seed.id}.take(12))
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){}
    }
    if(seed!=null&&NativeMusicCatalog.enabled){
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
            if(busy){Text("Encontrando músicas relacionadas",fontSize=16.sp,fontWeight=FontWeight.Bold);LinearProgressIndicator(Modifier.fillMaxWidth())}
            val visible=filterRecommendedSongs(related,hidden)
            val albumSongs=filterRecommendedSongs(albumData.songs,hidden).filterNot{row->visible.any{it.id==row.id}}
            albumData.album?.let{album->
                    Card(onClick={onAlbum(album)},colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface),modifier=Modifier.fillMaxWidth()){
                        Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                            NeroArtwork(model=album.artwork?:seed.thumbnail,contentDescription=null,modifier=Modifier.size(76.dp).clip(RoundedCornerShape(8.dp)),contentScale=ContentScale.Crop)
                            Column(Modifier.weight(1f).padding(start=12.dp)){Text("Do mesmo álbum",color=MaterialTheme.colorScheme.secondary,fontSize=12.sp);Text(album.title,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)}
                            Icon(Icons.Default.ChevronRight,"Abrir álbum",tint=MaterialTheme.colorScheme.secondary)
                        }
                    }
                    if(albumSongs.isNotEmpty())PlayerRelatedRows(albumSongs,canPlay){hit->
                        val (queue,index)=nativeQueue(albumSongs,hit)
                        onQueue(queue.withOrigin(PlaybackOrigin("album",album.title,album.url,album.credit,album.artwork)),index)
                    }
                }
                Text("Músicas relacionadas",fontSize=20.sp,fontWeight=FontWeight.Bold)
                if(visible.isEmpty()&&!busy){
                    Text("Nenhuma sugestão disponível agora.",color=MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick={reload++}){Text("Tentar novamente")}
                }
                else if(visible.isNotEmpty())PlayerRelatedRows(visible,canPlay){hit->
                    val (queue,index)=nativeQueue(visible,hit)
                    onQueue(queue.withOrigin(PlaybackOrigin("related","Relacionadas a "+seed.title,"")),index)
                }
        }
    }
    if(artist.isNotBlank())ArtistProfileCard(artist,onOpen={onArtist(primaryArtistName(artist))},fallbackArtwork=seed?.thumbnail,onArtist=onArtist)
}
@Composable
private fun PlayerRelatedRows(rows:List<NativeMusicHit>,canPlay:Boolean,onPlay:(NativeMusicHit)->Unit){
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        rows.forEach{hit->
            Row(Modifier.fillMaxWidth().neroTrackTap(hit.reference().id,canPlay,hit.title){onPlay(hit)},verticalAlignment=Alignment.CenterVertically){
                NeroArtwork(model=hit.thumbnail,contentDescription=null,modifier=Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)),contentScale=ContentScale.Crop)
                Column(Modifier.weight(1f).padding(horizontal=10.dp)){Text(hit.title,maxLines=2,overflow=TextOverflow.Ellipsis);Text(displayArtistName(hit.artist),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
                NowTrackAction(hit.reference().id,canPlay){onPlay(hit)}
            }
        }
    }
}
