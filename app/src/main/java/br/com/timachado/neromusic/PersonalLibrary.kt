package br.com.timachado.neromusic

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.text.DateFormat
import java.util.Date



internal data class Mix(val id:String,val name:String,val ids:List<Long>)
internal data class Heard(val id:String,val title:String,val artist:String,val at:Long)
private fun prefs(context:Context)=context.getSharedPreferences("nero_personal",Context.MODE_PRIVATE)
internal fun mixes(context:Context):List<Mix> = runCatching {
    val array=JSONArray(prefs(context).getString("mixes","[]") ?: "[]")
    (0 until array.length()).map { i ->
        val o=array.getJSONObject(i); val ids=o.getJSONArray("tracks")
        Mix(o.getString("id"),o.getString("name"),(0 until ids.length()).map { ids.getLong(it) }.distinct())
    }
}.getOrDefault(emptyList())
internal fun saveMixes(context:Context, list:List<Mix>) {
    val data=JSONArray()
    list.forEach { m -> data.put(JSONObject().put("id",m.id).put("name",m.name).put("tracks",JSONArray(m.ids))) }
    prefs(context).edit().putString("mixes",data.toString()).apply()
}
internal fun guestHistory(context:Context):List<Heard> = runCatching {
    val array=JSONArray(prefs(context).getString("history","[]") ?: "[]")
    (0 until array.length()).map { i ->
        val o=array.getJSONObject(i)
        Heard(o.getString("id"),o.getString("title"),o.optString("artist"),o.getLong("at"))
    }
}.getOrDefault(emptyList())
internal fun mergeRecentHistory(local:List<Heard>,cloud:List<Heard>):List<Heard> =
    (local+cloud).sortedByDescending{it.at}.distinctBy{it.id}.take(100)

// Separate local history per account. Nothing here is sent to the server.
internal object NeroLocalRecent{
    private fun key(uid:String)="recent:"+NeroAccountLibraryStore.fileName(uid)
    private fun settingsKey(uid:String)="recent_enabled:"+NeroAccountLibraryStore.fileName(uid)
    private fun active(uid:String)=NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==uid
    fun enabled(context:Context,uid:String)=prefs(context).getBoolean(settingsKey(uid),true)
    fun setEnabled(context:Context,uid:String,value:Boolean){
        require(active(uid));prefs(context).edit().putBoolean(settingsKey(uid),value).apply()
        if(!value)NeroTasteListening.clear(context,uid)
    }
    fun isHistoryKey(key:String?)=key==null||key=="history"||key.startsWith("recent:")
    @Synchronized fun read(context:Context,uid:String):List<Heard>{
        if(!active(uid))return emptyList()
        return runCatching{
            val data=JSONArray(prefs(context).getString(key(uid),"[]")?:"[]")
            (0 until data.length()).map{i->
                val row=data.getJSONObject(i)
                Heard(row.getString("id"),row.getString("title"),row.optString("artist"),row.getLong("at"))
            }.take(100)
        }.getOrDefault(emptyList())
    }
    @Synchronized fun record(context:Context,uid:String,ref:OnlineRef,at:Long){
        if(!active(uid)||!enabled(context,uid)||!portableRef(ref))return
        val rows=mergeRecentHistory(listOf(Heard(ref.id,ref.title.take(300),ref.artist.take(300),at)),read(context,uid))
        val data=JSONArray()
        rows.forEach{h->data.put(JSONObject().put("id",h.id).put("title",h.title).put("artist",h.artist).put("at",h.at))}
        if(active(uid))prefs(context).edit().putString(key(uid),data.toString()).apply()
    }
    @Synchronized fun clear(context:Context,uid:String){
        require(active(uid));prefs(context).edit().remove(key(uid)).apply()
        NeroTasteListening.clear(context,uid)
    }
}
internal fun history(context:Context):List<Heard>{
    if(!NeroSupabase.identityReady.value)return emptyList()
    val uid=NeroSupabase.activeUid.value?:return guestHistory(context)
    val cloud=runCatching{NeroAccountLibraryStore.read(context,uid)?.pending?.history.orEmpty().map{Heard(it.ref.id,it.ref.title,it.ref.artist,it.at)}}.getOrDefault(emptyList())
    val local=NeroLocalRecent.read(context,uid)
    return if(NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==uid)mergeRecentHistory(local,cloud)else emptyList()
}
internal fun recordListening(context:Context,id:String,title:String,artist:String) {
    val records=(listOf(Heard(id,title,artist,System.currentTimeMillis()))+guestHistory(context).filterNot { it.id==id }).take(100)
    val data=JSONArray()
    records.forEach { h -> data.put(JSONObject().put("id",h.id).put("title",h.title).put("artist",h.artist).put("at",h.at)) }
    prefs(context).edit().putString("history",data.toString()).apply()
}

@Composable
internal fun PersonalLibraryScreen(historyMode:Boolean, tracks:List<Track>, granted:Boolean, canPlay:Boolean,
    onPermission:()->Unit, onPlay:(List<Track>,Int,PlaybackOrigin?)->Unit, onShuffle:(List<Track>,PlaybackOrigin?)->Unit,initialSelection:String?=null) {
    val context=LocalContext.current
    var playlists by remember { mutableStateOf(mixes(context)) }
    val historyUid by NeroSupabase.activeUid.collectAsState()
    val historyReady by NeroSupabase.identityReady.collectAsState()
    val historyChanges by NeroAccountSync.changes.collectAsState()
    val historyScope=rememberCoroutineScope()
    var recent by remember(historyUid,historyReady) { mutableStateOf(history(context)) }
    var selectedId by remember(initialSelection) { mutableStateOf(initialSelection) }
    var showEditor by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf("") }
    var deleteConfirm by remember { mutableStateOf(false) }
    var clearConfirm by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var playlistFilter by remember { mutableStateOf("") }
    var sortByName by remember { mutableStateOf(false) }
    var sharing by remember{mutableStateOf<SharedPlaylist?>(null)}
    sharing?.let{PlaylistShareDialog(it,onClose={sharing=null})}
    val selected=playlists.firstOrNull { it.id==selectedId }
    val trackMap=remember(tracks) { tracks.associateBy { it.id } }
    fun persist(list:List<Mix>) { playlists=list;saveMixes(context,list) }
    fun update(mix:Mix) { persist(playlists.map { if(it.id==mix.id)mix else it }) }
    LaunchedEffect(historyMode,historyUid,historyReady,historyChanges) {
        if(historyMode) while(true) { recent=history(context);delay(1500) }
    }
    androidx.activity.compose.BackHandler(enabled=!historyMode && selected!=null) {
        if(adding) { adding=false;query="" } else selectedId=null
    }
    if(showEditor) {
        AlertDialog(onDismissRequest={showEditor=false},title={Text(if(selected==null)"Nova playlist" else "Renomear playlist")},
            text={OutlinedTextField(editName,{editName=it.take(80)},singleLine=true,label={Text("Nome")})},
            confirmButton={TextButton(enabled=editName.isNotBlank(),onClick={
                val name=editName.trim()
                if(selected==null) { val new=Mix(UUID.randomUUID().toString(),name,emptyList());persist(playlists+new);selectedId=new.id }
                else update(selected.copy(name=name))
                showEditor=false
            }){Text("Salvar")}},dismissButton={TextButton(onClick={showEditor=false}){Text("Cancelar")}})
    }
    if(deleteConfirm && selected!=null) AlertDialog(onDismissRequest={deleteConfirm=false},title={Text("Excluir playlist?")},
        text={Text("Os arquivos de música serão preservados.")},confirmButton={TextButton(onClick={
            persist(playlists.filterNot { it.id==selected.id });selectedId=null;adding=false;deleteConfirm=false
        }){Text("Excluir")}},dismissButton={TextButton(onClick={deleteConfirm=false}){Text("Cancelar")}})
    if(clearConfirm) AlertDialog(onDismissRequest={clearConfirm=false},title={Text("Limpar histórico?")},
        text={Text(if(historyUid!=null)"O histórico recente deste aparelho e o histórico sincronizado da conta serão limpos. O Replay local não será alterado." else "O histórico de visitante e as estatísticas Replay serão limpos. As músicas e playlists não serão alteradas.")},confirmButton={TextButton(onClick={
            val owner=historyUid
            clearConfirm=false
            if(historyReady&&NeroSupabase.activeUid.value==owner){
                if(owner==null){NeroReplay.clear(context);prefs(context).edit().remove("history").apply();recent=emptyList()}
                else historyScope.launch{
                    try{NeroAccountSync.clearHistory(context,owner);if(NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==owner){NeroLocalRecent.clear(context,owner);recent=history(context)}}
                    catch(e:CancellationException){throw e}catch(_:Exception){android.widget.Toast.makeText(context,"Não foi possível limpar o histórico.",android.widget.Toast.LENGTH_SHORT).show()}
                }
            }
        }){Text("Limpar")}},dismissButton={TextButton(onClick={clearConfirm=false}){Text("Cancelar")}})

    val reorderKeys=if(!historyMode&&!adding)selected?.ids?.filter{it in trackMap}?.map{it.toString()}.orEmpty() else emptyList()
    val reorderState=remember(selectedId){NeroReorderState()}
    val reorderList=rememberLazyListState()
    val move:(String,String)->Unit={from,to->
        val current=mixes(context);val live=current.firstOrNull{it.id==selectedId}
        val a=from.toLongOrNull();val b=to.toLongOrNull()
        if(live!=null&&live==selected&&a!=null&&b!=null){
            val next=neroMoveOrder(live.ids,a,b)
            if(next!=live.ids)persist(current.map{if(it.id==live.id)live.copy(ids=next)else it})
        }
    }
    LazyColumn(Modifier.fillMaxWidth().neroReorderGesture(reorderList,reorderState,reorderKeys,!historyMode&&!adding,move),state=reorderList,verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=12.dp)) {
        if(historyMode) {
            item {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Ouvidas recentemente",fontSize=20.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                    TextButton(enabled=recent.isNotEmpty(),onClick={clearConfirm=true}){Text("Limpar")}
                }
                Text(if(historyUid!=null)"Até 100 faixas online recentes da conta. Controle os registros locais e a sincronização em NERO Cloud." else "Histórico local de visitante das últimas 100 faixas distintas.",fontSize=12.sp,color=Color.LightGray)
            }
            if(recent.isEmpty()) item { Text("As músicas reproduzidas no NERO aparecerão aqui.",color=Color.LightGray) }
            if(!granted) item { TextButton(onClick=onPermission){Text("Permitir acesso às músicas locais")} }
            items(recent,key={it.id}) { h ->
                val track=h.id.toLongOrNull()?.let { trackMap[it] }
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface,RoundedCornerShape(12.dp)).neroTrackTap(h.id,canPlay&&track!=null,h.title){track?.let{onPlay(listOf(it),0,null)}}.padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Default.History,null,tint=MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                        Text(h.title,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis,color=nowTrackColor(h.id));NowTrackStatus(h.id)
                        Text(displayArtistName(h.artist), fontSize=12.sp,color=Color.LightGray,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(h.at)),fontSize=11.sp,color=Color.LightGray)
                    }
                    if(track!=null) NowTrackAction(h.id,canPlay){onPlay(listOf(track),0,null)}
                    else Text("Registro",fontSize=11.sp,color=Color.LightGray)
                }
            }
        } else if(selected==null) {
            item {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Minhas playlists",fontSize=22.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                    FilledTonalIconButton(onClick={editName="";showEditor=true}){Icon(Icons.Default.Add,"Nova playlist")}
                }
                Text("Organize suas músicas do aparelho.",fontSize=12.sp,color=Color.LightGray)
                OutlinedTextField(playlistFilter,{playlistFilter=it},singleLine=true,modifier=Modifier.fillMaxWidth(),placeholder={Text("Buscar playlists")},leadingIcon={Icon(Icons.Default.Search,null)})
                FilterChip(selected=sortByName,onClick={sortByName=!sortByName},label={Text(if(sortByName)"Ordem alfabética" else "Ordem de criação")})
            }
            if(playlists.isEmpty()) item { Text("Crie sua primeira playlist.",color=Color.LightGray) }
            val visible=playlists.filter{it.name.contains(playlistFilter,true)}.let{if(sortByName)it.sortedBy{mix->mix.name.lowercase(java.util.Locale.ROOT)} else it}
            if(playlists.isNotEmpty()&&visible.isEmpty())item{Text("Nenhuma playlist encontrada.",color=Color.LightGray)}
            items(visible,key={it.id}) { mix ->
                Card(onClick={selectedId=mix.id;adding=false;query=""},modifier=Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        PlaylistArtwork(mix.ids.mapNotNull{trackMap[it]},Modifier.size(64.dp))
                        Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                            Text(mix.name,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Text(mix.ids.size.toString()+" músicas",fontSize=12.sp,color=Color.LightGray)
                        }
                        Icon(Icons.Default.KeyboardArrowRight,"Abrir")
                    }
                }
            }
        } else {
            val queue=selected.ids.mapNotNull { trackMap[it] }
            item {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick={if(adding){adding=false;query=""}else selectedId=null}){Icon(Icons.Default.ArrowBack,"Voltar")}
                    Text(selected.name,fontSize=20.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
                    IconButton(onClick={editName=selected.name;showEditor=true}){Icon(Icons.Default.Edit,"Renomear")}
                    IconButton(onClick={deleteConfirm=true}){Icon(Icons.Default.Delete,"Excluir playlist")}
                }
                Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){PlaylistArtwork(queue,Modifier.widthIn(max=210.dp).fillMaxWidth().aspectRatio(1f))}
                Text("${selected.ids.size} músicas · ${queue.size} disponíveis · "+playlistDuration(queue),color=Color.LightGray,fontSize=13.sp)
                OutlinedButton(enabled=queue.isNotEmpty(),onClick={sharing=SharedPlaylist(selected.name,queue.map{SharedSong(it.title,it.artist)})},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Share,null);Spacer(Modifier.width(8.dp));Text("Compartilhar playlist")}
                if(!granted) TextButton(onClick=onPermission){Text("Permitir acesso às músicas locais")}
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(enabled=canPlay && queue.isNotEmpty(),onClick={onPlay(queue,0,PlaybackOrigin("local_playlist",selected.name,selected.id))},modifier=Modifier.weight(1f)){Icon(Icons.Default.PlayArrow,null);Text("Reproduzir")}
                    OutlinedButton(onClick={adding=!adding;query=""},enabled=granted,modifier=Modifier.weight(1f)){Text(if(adding)"Concluir" else "Adicionar")}
                }
                OutlinedButton(enabled=canPlay&&queue.isNotEmpty(),onClick={onShuffle(queue,PlaybackOrigin("local_playlist",selected.name,selected.id))},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Shuffle,null);Spacer(Modifier.width(8.dp));Text("Reprodução aleatória")}
                if(!adding)NeroReorderHint(queue.size,reorderState)
                if(adding) OutlinedTextField(query,{query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("Filtrar músicas")})
                else if(queue.size<selected.ids.size) Text("Algumas faixas não estão acessíveis.",color=Color.LightGray,fontSize=12.sp)
            }
            if(adding) {
                val candidates=tracks.filter { it.id !in selected.ids && (it.title.contains(query,true)||it.artist.contains(query,true)) }
                if(candidates.isEmpty()) item { Text("Nenhuma faixa disponível para adicionar.",color=Color.LightGray) }
                items(candidates,key={it.id}) { t ->
                    TrackLine(t, Icons.Default.Add,"Adicionar à playlist") { update(selected.copy(ids=selected.ids+t.id)) }
                }
            } else {
                if(queue.isEmpty()) item { Text("Adicione músicas para começar.",color=Color.LightGray) }
                items(queue,key={it.id.toString()}) { t ->
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface,RoundedCornerShape(12.dp)).neroReorderRow(reorderState,t.id.toString(),reorderKeys,true,move).neroTrackTap(t.id.toString(),canPlay,t.title){onPlay(queue,queue.indexOf(t),PlaybackOrigin("local_playlist",selected.name,selected.id))}.padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
                        LocalArtwork(t,Modifier.size(44.dp))
                        NowTrackAction(t.id.toString(),canPlay){onPlay(queue,queue.indexOf(t),PlaybackOrigin("local_playlist",selected.name,selected.id))}
                        Column(Modifier.weight(1f)) {
                            Text(t.title,maxLines=1,overflow=TextOverflow.Ellipsis,color=nowTrackColor(t.id.toString()));NowTrackStatus(t.id.toString())
                            Text(displayArtistName(t.artist),fontSize=12.sp,color=Color.LightGray,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        IconButton(onClick={update(selected.copy(ids=selected.ids.filterNot { it==t.id }))}){Icon(Icons.Default.RemoveCircleOutline,"Retirar da playlist")}
                    }
                }
            }
        }
    }
}
@Composable
private fun TrackLine(t:Track,icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface,RoundedCornerShape(12.dp)).padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
        LocalArtwork(t,Modifier.size(44.dp))
        Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
            Text(t.title,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(displayArtistName(t.artist),fontSize=12.sp,color=Color.LightGray,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        IconButton(onClick=onClick){Icon(icon,label,tint=MaterialTheme.colorScheme.primary)}
    }
}
