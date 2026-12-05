package br.com.timachado.neromusic

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class OfflineState(val saved:List<OpenTrack> = emptyList(),val active:OpenTrack?=null,val progress:Float=0f,val notice:String?=null,val batchTotal:Int=0,val batchDone:Int=0,val nativeSaved:List<NativeOfflineTrack> = emptyList(),val nativeActive:NativeMusicHit?=null,val wifiOnly:Boolean=true,val removing:Boolean=false,val economical:Boolean=false,val cancelling:Boolean=false)
internal class OfflineManager(private val context:Context){
    private val _state=MutableStateFlow(OfflineState(wifiOnly=wifiOnlyDownloads(context),economical=economicalDownloads(context)))
    val state=_state.asStateFlow()
    private var downloadJob:Job?=null
    fun cancelDownload(){
        val job=downloadJob?:return
        if(!job.isActive)return
        _state.update{it.copy(cancelling=true)}
        job.cancel(CancellationException("Download cancelado"))
    }
    private suspend fun runDownload(action:suspend ()->Unit){
        if(downloadJob!=null||_state.value.removing)return
        if(!NeroPlaybackAccess.allowed()){notify(premiumOfflineMessage);return}
        val job=currentCoroutineContext()[Job]?:return
        downloadJob=job
        try{action()}
        catch(e:CancellationException){
            // A file may have finished just before cancellation; refresh the list.
            if(_state.value.cancelling)withContext(NonCancellable){reload()}
            throw e
        }
        finally{
            if(downloadJob===job){
                downloadJob=null
                _state.update{state->state.copy(cancelling=false,notice=if(state.cancelling)"Download interrompido. Músicas já salvas foram preservadas." else state.notice)}
            }
        }
    }
    fun setWifiOnly(value:Boolean){
        setWifiOnlyDownloads(context,value)
        _state.update{it.copy(wifiOnly=value,notice=null)}
    }
    fun setEconomical(value:Boolean){
        setEconomicalDownloads(context,value)
        _state.update{it.copy(economical=value)}
    }
    fun notify(message:String){_state.update{it.copy(notice=message)}}
    suspend fun remove(id:String){
        if(downloadJob!=null||_state.value.active!=null||_state.value.nativeActive!=null||_state.value.batchTotal>0||_state.value.removing)return
        _state.update{it.copy(removing=true,notice=null)}
        try{
            val native=_state.value.nativeSaved.firstOrNull{"youtube:"+it.hit.id==id}
            val open=_state.value.saved.firstOrNull{"commons:"+it.id==id}
            if(native!=null)removeNativeDownload(context,native.hit.id)
            else if(open!=null)removeOpenDownload(context,open)
            else return
            reload()
            _state.update{it.copy(notice="Download removido. Seus favoritos e playlists foram preservados.")}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){reload();_state.update{it.copy(notice="Não foi possível remover o arquivo.")}}
        finally{_state.update{it.copy(removing=false)}}
    }
    suspend fun reload(){
        try{val rows=downloaded(context);val native=nativeOfflineTracks(context);_state.update{it.copy(saved=rows,nativeSaved=native)}}
        catch(e:CancellationException){throw e}catch(_:Exception){_state.update{it.copy(notice="Não foi possível consultar os downloads.")}}
    }
    suspend fun save(track:OpenTrack){
        if(_state.value.batchTotal>0||_state.value.nativeActive!=null||_state.value.removing)return
        runDownload{saveOne(track)}
    }
    suspend fun savePlaylist(tracks:List<OpenTrack>){
        if(_state.value.active!=null||_state.value.nativeActive!=null||_state.value.batchTotal>0||_state.value.removing)return
        val rows=tracks.filter(::allowed).distinctBy{it.id}
        if(rows.isEmpty())return
        runDownload{
        _state.update{it.copy(batchTotal=rows.size,batchDone=0,notice=null)}
        try{
            val owner=NeroSupabase.activeUid.value
            for(track in rows){
                currentCoroutineContext().ensureActive()
                requireOfflinePremium(owner)
                if(_state.value.saved.none{it==track})saveOne(track)
                _state.update{it.copy(batchDone=it.batchDone+1)}
            }
            val count=rows.count{track->_state.value.saved.any{it==track}}
            _state.update{it.copy(notice="$count de "+rows.size+" faixas disponíveis offline.")}
        }catch(_:OfflinePremiumRequired){notify(premiumOfflineMessage)}finally{_state.update{it.copy(batchTotal=0,batchDone=0)}}
        }
    }
    suspend fun saveNative(hit:NativeMusicHit){
        if(!NeroPlaybackAccess.allowed()){notify(premiumOfflineMessage);return}
        if(!nativeOfflineAuthorized(hit)){notify("Esta música está disponível para ouvir online.");return}
        if(_state.value.active!=null||_state.value.nativeActive!=null||_state.value.batchTotal>0||_state.value.removing)return
        runDownload{
        _state.update{it.copy(nativeActive=hit,progress=0f,notice=null)}
        try{
            saveNativeAudio(context,hit){fraction->_state.update{it.copy(progress=fraction)}}
            val rows=nativeOfflineTracks(context)
            check(rows.any{it.hit.id==hit.id})
            _state.update{it.copy(nativeSaved=rows,notice="Música disponível offline.")}
        }catch(e:CancellationException){throw e}
        catch(_:OfflinePremiumRequired){notify(premiumOfflineMessage)}
        catch(_:WifiDownloadRequired){notify("Conecte-se ao Wi-Fi ou altere a preferência em Downloads.")}
        catch(_:Exception){_state.update{it.copy(notice="Não foi possível baixar esta música. Verifique a conexão e tente novamente.")}}
        finally{_state.update{it.copy(nativeActive=null,progress=0f)}}
        }
    }
    private suspend fun saveOne(track:OpenTrack){
        if(!allowed(track)||_state.value.active!=null)return
        _state.update{it.copy(active=track,progress=0f,notice=null)}
        try{
            saveAudio(context,track){fraction->_state.update{it.copy(progress=fraction)}}
            val rows=downloaded(context)
            check(rows.any{it==track})
            _state.update{it.copy(saved=rows,notice="Música disponível offline.")}
        }catch(e:CancellationException){throw e}
        catch(_:OfflinePremiumRequired){notify(premiumOfflineMessage)}
        catch(_:WifiDownloadRequired){notify("Conecte-se ao Wi-Fi ou altere a preferência em Downloads.")}
        catch(_:Exception){_state.update{it.copy(notice="Falha ao baixar. Confira o espaço livre e a conexão.")}}
        finally{_state.update{it.copy(active=null,progress=0f)}}
    }
}
@Composable
internal fun OfflinePlayerButton(track:OpenTrack?,local:Boolean,state:OfflineState,onSave:(OpenTrack)->Unit,onOpen:()->Unit,onInfo:()->Unit,enabled:Boolean){
    val premium=rememberOfflinePremium()
    val offer=LocalNeroPremiumOffer.current
    val saved=track!=null&&state.saved.any{it==track}
    val active=track!=null&&state.active?.id==track.id
    val label=when{saved->"Baixada · ouvir offline";local->"Arquivo no aparelho";active->"Baixando "+(state.progress*100).toInt()+"%";!premium->"Ouça offline com Premium";else->"Baixar para ouvir offline"}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
        OutlinedButton(enabled=enabled&&!active&&((state.active==null&&state.nativeActive==null&&state.batchTotal==0)||saved||track==null),onClick={
            if(saved)onOpen()else if(local)onInfo()else if(!premium)offer()else if(track!=null&&allowed(track))onSave(track)else onInfo()
        },modifier=Modifier.fillMaxWidth()){
            Icon(if(saved||local)Icons.Default.CheckCircle else if(!premium)Icons.Default.Lock else Icons.Default.Download,null,tint=if(saved||local)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary )
            Spacer(Modifier.width(8.dp));Text(label)
        }
        if(active)LinearProgressIndicator(progress={state.progress},modifier=Modifier.fillMaxWidth())
        if(track!=null)state.notice?.let{Text(it,fontSize=12.sp,color=Color.LightGray)}
    }
}
@Composable
internal fun NativeDownloadIcon(hit:NativeMusicHit,state:OfflineState,onSave:(NativeMusicHit)->Unit,onOpen:()->Unit){
    val premium=rememberOfflinePremium()
    val offer=LocalNeroPremiumOffer.current
    val saved=state.nativeSaved.any{it.hit.id==hit.id}
    val active=state.nativeActive?.id==hit.id
    val busy=state.nativeActive!=null||state.active!=null||state.batchTotal>0
    IconButton(enabled=saved||!busy,onClick={if(saved)onOpen()else if(!premium)offer()else onSave(hit)}){
        if(active)CircularProgressIndicator(modifier=Modifier.size(22.dp),strokeWidth=2.dp)
        else Icon(if(saved)Icons.Default.CheckCircle else if(!premium)Icons.Default.Lock else Icons.Default.Download,if(saved)"Baixada · abrir downloads" else if(!premium)"Ouça offline com Premium" else "Baixar música",tint=if(saved)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary )
    }
}
@Composable
internal fun OfflineLibrary(state:OfflineState,canPlay:Boolean,onBrowse:()->Unit,onPlay:(List<MediaItem>,Int)->Unit,onWifiChange:(Boolean)->Unit={},onRemove:(String)->Unit={},onQualityChange:(Boolean)->Unit={},onCancelDownload:()->Unit={}){
    val context=androidx.compose.ui.platform.LocalContext.current
    val premium=rememberOfflinePremium()
    val rows=state.saved
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val visible=remember(rows,filter){
        val term=filter.trim()
        if(term.isEmpty()) rows else rows.filter{it.title.contains(term,ignoreCase=true)||it.artist.contains(term,ignoreCase=true)}
    }
    val nativeVisible=remember(state.nativeSaved,filter){
        val term=filter.trim()
        state.nativeSaved.filter{term.isEmpty()||it.hit.title.contains(term,true)||it.hit.artist.contains(term,true)}
    }
    val manual=rememberNeroManualOrder("downloads")
    val identityReady by NeroSupabase.identityReady.collectAsState()
    val allKeys=state.nativeSaved.map{"youtube:"+it.hit.id}+rows.map{"commons:"+it.id}
    val nativeMap=nativeVisible.associateBy{"youtube:"+it.hit.id}
    val openMap=visible.associateBy{"commons:"+it.id}
    val keys=manual.ids(allKeys).filter{it in nativeMap||it in openMap}
    val queue=keys.mapNotNull{id->nativeMap[id]?.item(context)?:openMap[id]?.let{it.item(Uri.fromFile(audioFile(context,it)))}}.withOrigin(PlaybackOrigin("offline","Downloads",""))
    val drag=rememberNeroReorderState()
    val listState=rememberLazyListState()
    val reorderEnabled=identityReady&&filter.isBlank()
    val move:(String,String)->Unit={from,to->if(reorderEnabled)manual.move(allKeys,from,to)}
    val total=rows.size+state.nativeSaved.size
    val canRemove=state.active==null&&state.nativeActive==null&&state.batchTotal==0&&!state.removing
    var pendingRemoval by remember{mutableStateOf<Pair<String,String>?>(null)}
    pendingRemoval?.let{entry->
        AlertDialog(onDismissRequest={pendingRemoval=null},title={Text("Remover download?")},
            text={Text(entry.second+" será removida do armazenamento offline, mas continuará nos seus favoritos e playlists.")},
            confirmButton={TextButton(enabled=canRemove,onClick={pendingRemoval=null;onRemove(entry.first)}){Text("Remover")}},
            dismissButton={TextButton(onClick={pendingRemoval=null}){Text("Cancelar")}})
    }
    LazyColumn(Modifier.fillMaxSize().neroReorderGesture(listState,drag,keys,reorderEnabled,move),state=listState,verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=16.dp)){
        item{
            Text("Downloads",fontSize=25.sp,fontWeight=FontWeight.Bold)
            if(!premium)PremiumOfflineCard()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text("Baixar somente pelo Wi-Fi",fontWeight=FontWeight.Medium)
                    Text("Economize seus dados móveis",fontSize=12.sp,color=Color.LightGray)
                }
                Switch(checked=state.wifiOnly,onCheckedChange=onWifiChange)
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text("Qualidade econômica",fontWeight=FontWeight.Medium)
                    Text(if(state.economical)"Menor bitrate disponível" else "Maior bitrate disponível",fontSize=12.sp,color=Color.LightGray)
                    Text("Aplica-se a novos downloads do catálogo online.",fontSize=11.sp,color=Color.LightGray)
                }
                Switch(checked=state.economical,onCheckedChange=onQualityChange)
            }
            Text(total.toString()+" músicas disponíveis offline · "+String.format(java.util.Locale.forLanguageTag("pt-BR"),"%.1f MB",(rows.sumOf{it.size}+state.nativeSaved.sumOf{it.size})/1048576.0),color=Color.LightGray,fontSize=13.sp)
            if(reorderEnabled)NeroReorderHint(total,drag)
            if(total>0){
                OutlinedTextField(
                    value=filter,onValueChange={filter=it.take(100)},modifier=Modifier.fillMaxWidth(),
                    singleLine=true,placeholder={Text("Buscar nos downloads")},
                    leadingIcon={Icon(Icons.Default.Search,null)},
                    trailingIcon={if(filter.isNotEmpty())IconButton(onClick={filter=""}){Icon(Icons.Default.Close,"Limpar busca")}}
                )
                if(queue.isNotEmpty()){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                        Button(enabled=canPlay,onClick={onPlay(queue,0)},modifier=Modifier.weight(1f)){
                            Icon(Icons.Default.PlayArrow,null);Spacer(Modifier.width(4.dp));Text("Reproduzir")
                        }
                        OutlinedButton(enabled=canPlay,onClick={onPlay(queue.shuffled(),0)},modifier=Modifier.weight(1f)){
                            Icon(Icons.Default.Shuffle,null);Spacer(Modifier.width(4.dp));Text("Aleatório")
                        }
                    }
                }else Text("Nenhum download corresponde à busca.",color=Color.LightGray,fontSize=13.sp)
            }
            if(state.batchTotal>0)Text("Playlist: "+state.batchDone+" de "+state.batchTotal+" verificadas",color=Color.LightGray)
            if(state.active!=null||state.nativeActive!=null||state.batchTotal>0||state.cancelling){
                OutlinedButton(enabled=!state.cancelling,onClick=onCancelDownload,modifier=Modifier.fillMaxWidth()){
                    Icon(Icons.Default.Close,null)
                    Spacer(Modifier.width(8.dp))
                    Text(if(state.cancelling)"Cancelando…" else "Cancelar download")
                }
            }
            state.nativeActive?.let{hit->
                Text("Baixando "+hit.title,maxLines=2)
                LinearProgressIndicator(progress={state.progress},modifier=Modifier.fillMaxWidth())
                Text((state.progress*100).toInt().toString()+"%",color=Color.LightGray)
            }
            state.active?.let{track->
                Text("Baixando "+track.title,maxLines=2)
                LinearProgressIndicator(progress={state.progress},modifier=Modifier.fillMaxWidth())
                Text((state.progress*100).toInt().toString()+"%",color=Color.LightGray)
            }
            state.notice?.let{Text(it,color=Color.LightGray,fontSize=12.sp)}
            if(total==0&&premium)Card(modifier=Modifier.fillMaxWidth()){
                Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Icon(Icons.Default.DownloadForOffline,null,tint=MaterialTheme.colorScheme.secondary ,modifier=Modifier.size(42.dp))
                    Text("Leve suas músicas com você",fontSize=19.sp,fontWeight=FontWeight.Bold)
                    Text("Baixe músicas para ouvir sem internet. As faixas salvas aparecem aqui.",color=Color.LightGray)
                    Button(onClick=onBrowse){Text("Encontrar músicas para baixar")}
                }
            }else if(premium)TextButton(onClick=onBrowse){Text("Encontrar mais músicas")}
        }
        items(keys,key={it}){id->
            val entry=nativeMap[id]
            val position=keys.indexOf(id)
            if(entry!=null){
            Row(Modifier.fillMaxWidth().neroReorderRow(drag,id,keys,reorderEnabled,move).neroTrackTap("youtube:"+entry.hit.id,canPlay,entry.hit.title){onPlay(queue,position)},verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Default.CheckCircle,null,tint=MaterialTheme.colorScheme.primary ,modifier=Modifier.size(38.dp))
                Column(Modifier.weight(1f).padding(horizontal=10.dp)){
                    Text(entry.hit.title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium,color=nowTrackColor("youtube:"+entry.hit.id));NowTrackStatus("youtube:"+entry.hit.id)
                    Text(displayArtistName(entry.hit.artist),fontSize=12.sp,color=Color.LightGray)
                    Text("Disponível offline · "+String.format(java.util.Locale.forLanguageTag("pt-BR"),"%.1f MB",entry.size/1048576.0),fontSize=11.sp,color=MaterialTheme.colorScheme.primary )
                }
                IconButton(enabled=canRemove,onClick={pendingRemoval=("youtube:"+entry.hit.id) to entry.hit.title}){Icon(Icons.Default.DeleteOutline,"Remover download")}
                NowTrackAction("youtube:"+entry.hit.id,canPlay){onPlay(queue,position)}
            }
            }else{
            val track=openMap[id]?:return@items
            Row(Modifier.fillMaxWidth().neroReorderRow(drag,id,keys,reorderEnabled,move).neroTrackTap("commons:"+track.id,canPlay,track.title){onPlay(queue,position)},verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Default.CheckCircle,null,tint=MaterialTheme.colorScheme.primary ,modifier=Modifier.size(38.dp))
                Column(Modifier.weight(1f).padding(horizontal=10.dp)){
                    Text(track.title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium,color=nowTrackColor("commons:"+track.id));NowTrackStatus("commons:"+track.id)
                    Text(displayArtistName(track.artist),maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=12.sp,color=Color.LightGray)
                    Text("Disponível offline · "+track.license+" · "+String.format(java.util.Locale.forLanguageTag("pt-BR"),"%.1f MB",track.size/1048576.0),fontSize=11.sp,color=MaterialTheme.colorScheme.primary )
                }
                IconButton(enabled=canRemove,onClick={pendingRemoval=("commons:"+track.id) to track.title}){Icon(Icons.Default.DeleteOutline,"Remover download")}
                NowTrackAction("commons:"+track.id,canPlay){onPlay(queue,position)}
            }
            }
        }
    }
}
