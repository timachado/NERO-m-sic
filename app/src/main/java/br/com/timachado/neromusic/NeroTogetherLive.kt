package br.com.timachado.neromusic

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

// Pure, bounded correction; no wall clock dependency on either device.
internal fun togetherTarget(position:Long,playing:Boolean,age:Long,rtt:Long):Long? {
    if(position !in 0..86400000L||age !in 0..12000L||rtt !in 0..2500L)return null
    return (position+if(playing)age+rtt/2 else 0L).coerceAtMost(86400000L)
}

@Composable
internal fun NeroTogetherLive(room:TogetherRoom,uid:String,player:Player,fresh:Boolean=true){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val premium by NeroPlaybackAccess.premium.collectAsState()
    var stopping by remember(room.id,uid){mutableStateOf(false)}
    var enabled by remember(room.id,uid){mutableStateOf(false)}
    var notice by remember(room.id,uid){mutableStateOf("Sincronização experimental nesta sala.")}
    var owned by remember(room.id,uid){mutableStateOf<String?>(null)}
    var selected by remember(room.id,uid){mutableStateOf<String?>(null)}
    var played by remember(room.id,uid){mutableStateOf(emptySet<String>())}
    var liveTitle by remember(room.id,uid){mutableStateOf("")}
    val latestRoom by rememberUpdatedState(room)
    fun active()=NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==uid
    suspend fun rpc(action:String,video:String="",position:Long=0,playing:Boolean=false):JSONObject{
        require(active())
        val session=NeroSupabase.session(context,false);require(session.uid==uid)
        val args=JSONObject().put("p_action",action).put("p_room",room.id).put("p_video",video).put("p_position",position).put("p_playing",playing)
        return JSONObject(NeroSupabase.rpc("nero_together_sync_v2",args,session.access)).also{require(active())}
    }
    fun pauseOwned(){
        if(!room.host){TogetherFollowerPlayback.pause(uid,room.id);return}
        if(owned!=null&&player.currentMediaItem?.mediaId==owned&&player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))player.pause()
    }
    fun load(hit:NativeMusicHit,position:Long){
        require(player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)&&player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)&&player.isCommandAvailable(Player.COMMAND_PREPARE))
        val item=hit.queueItem()
        neroResetTempoPitch(player)
        owned=item.mediaId
        player.setMediaItem(item,position)
        player.prepare()
    }
    LaunchedEffect(enabled,room.id,uid,player){
        while(enabled&&active()){
            if(room.host&&!NeroPlaybackAccess.allowed()){pauseOwned();enabled=false;notice="O anfitrião precisa de Premium verificado.";break}
            try{
                if(room.host){
                    val item=player.currentMediaItem
                    val video=item?.mediaId?.removePrefix("youtube:").orEmpty()
                    if(item==null||item.mediaId!=owned||latestRoom.songs.none{it.hit.id==video}||item.isNeroVideo()){
                        enabled=false;notice="Reprodução fora da sala. Sincronização encerrada."
                        try{rpc("stop")}catch(e:CancellationException){throw e}catch(_:Exception){}
                        break
                    }
                    neroResetTempoPitch(player)
                    rpc("publish",video,player.currentPosition.coerceAtLeast(0),player.isPlaying)
                    notice="Transmitindo estado da reprodução aos participantes."
                }else{
                    val start=SystemClock.elapsedRealtime()
                    val state=rpc("read")
                    val rtt=SystemClock.elapsedRealtime()-start
                    if(!state.optBoolean("active")){
                        pauseOwned();liveTitle="";notice="Aguardando o anfitrião."
                    }else{
                        val target=togetherTarget(state.getLong("position_ms"),state.getBoolean("playing"),state.getLong("age_ms"),rtt)
                        if(target==null){pauseOwned();notice="Rede lenta. Aguardando nova atualização."}
                        else{
                            val hit=NativeMusicHit(state.getString("video"),state.getString("title"),state.getString("artist"),0L)
                            val expected="youtube:"+hit.id
                            if(!TogetherFollowerPlayback.apply(uid,room.id,hit,target,state.getBoolean("playing"))){
                                enabled=false;notice="Você saiu da reprodução da sala ou o player está indisponível.";break
                            }
                            liveTitle=hit.title.take(300);notice="Acompanhando a reprodução do anfitrião."
                        }
                    }
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){
                if(!room.host)pauseOwned()
                notice="Sincronização indisponível. Tentando reconectar."
            }
            delay(3000L)
        }
    }
    DisposableEffect(room.id,uid,player){onDispose{runCatching{if(room.host)pauseOwned()else TogetherFollowerPlayback.end(uid,room.id)}}}
    Text("Ouvir juntos · experimental")
    Text("Mantenha esta sala aberta. Cada aparelho carrega sua própria faixa; atrasos de rede e buffering podem causar diferenças.")
    if(!premium&&room.host)Text("Somente o anfitrião precisa de Premium. Convidados podem ouvir gratuitamente.")
    if(enabled){
        val name=if(room.host)room.songs.firstOrNull{it.hit.id==selected}?.hit?.title.orEmpty() else liveTitle
        if(name.isNotBlank())Text("Na sala · "+name,style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
    if(room.host){
        fun startSong(hit:NativeMusicHit){
            if(!fresh||!active()||!NeroPlaybackAccess.allowed()||stopping||latestRoom.songs.none{it.hit.id==hit.id})return
            try{
                load(hit,0L)
                player.play()
                selected=hit.id
                played=played+hit.id
                enabled=true
            }catch(_:Exception){notice="Não foi possível preparar esta faixa."}
        }
        val next=togetherNext(room.songs,played,selected)
        val canStart=premium&&active()&&!stopping&&fresh
        if(next!=null){
            Text("Próxima por votação · "+next.votes+" voto(s)",style=MaterialTheme.typography.labelMedium)
            Button(enabled=canStart,onClick={startSong(next.hit)}){
                Text("Tocar "+next.hit.title,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }else if(room.songs.size>1){
            TextButton(enabled=canStart,onClick={played=setOfNotNull(selected)}){Text("Reiniciar ordem de reprodução")}
        }
        var picking by remember(room.id){mutableStateOf(false)}
        if(room.songs.isNotEmpty())TextButton(onClick={picking=!picking}){
            Text(if(picking)"Ocultar seleção" else "Escolher outra faixa")
        }
        if(picking)androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max=200.dp)){
            items(room.songs.size,key={room.songs[it].hit.id}){index->
                val song=room.songs[index]
                TextButton(enabled=canStart,onClick={startSong(song.hit);picking=false}){
                    Text((if(selected==song.hit.id)"✓ " else "▶ ")+song.hit.title)
                }
            }
        }
        if(enabled){
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedButton(onClick={pauseOwned()}){Text("Pausar")}
                OutlinedButton(onClick={if(player.currentMediaItem?.mediaId==owned&&player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))player.play()}){Text("Continuar")}
            }
        }
    }else if(!enabled)Button(enabled=active(),onClick={liveTitle="";enabled=true}){Text("Ouvir junto com anfitrião")}
    if(enabled)OutlinedButton(onClick={
        enabled=false;if(room.host)pauseOwned()else TogetherFollowerPlayback.end(uid,room.id)
        if(room.host){stopping=true;scope.launch{try{rpc("stop")}catch(e:CancellationException){throw e}catch(_:Exception){}finally{stopping=false}}}
        notice="Sincronização encerrada neste aparelho."
    }){Text("Parar sincronização")}
    Text(notice)
}
