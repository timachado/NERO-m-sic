package br.com.timachado.neromusic

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class NeroHomeMode{LOADING,GUEST,ACCOUNT}
internal fun neroHomeMode(ready:Boolean,uid:String?):NeroHomeMode=when{
    !ready->NeroHomeMode.LOADING
    uid==null->NeroHomeMode.GUEST
    else->NeroHomeMode.ACCOUNT
}

// Only distinct saved recording references; repeated copies across playlists
// are not additional signals. Albums contribute independently.
internal fun neroTasteSavedArtists(snapshot:CloudLibrarySnapshot?):List<String>{
    if(snapshot==null)return emptyList()
    val liked=snapshot.favorites.map{it.id}.toSet()
    val songs=snapshot.playlists.asSequence().flatMap{it.songs.asSequence()}
        .filter{it.id !in liked}.distinctBy{it.id}.take(800).map{it.artist}.toList()
    val albums=snapshot.albums.distinctBy{it.id}.take(200).map{it.credit}
    return (songs+albums).filter{it.isNotBlank()}
}
internal fun neroTasteSavedTrackIds(snapshot:CloudLibrarySnapshot?):List<String> =
    snapshot?.playlists.orEmpty().asSequence().flatMap{it.songs.asSequence()}.map{it.id}.distinct().take(5000).toList()

// Read only the authenticated owner's existing library. Never key by raw email,
// access a mailbox, request another OAuth scope or read the device guest library.
@Composable internal fun rememberNeroTasteLibrary(uid:String?):CloudLibrarySnapshot?{
    val context=LocalContext.current
    val activeUid by NeroSupabase.activeUid.collectAsState()
    val ready by NeroSupabase.identityReady.collectAsState()
    val revision by NeroAccountSync.changes.collectAsState()
    return key(uid,activeUid,ready){
        if(uid==null||!ready||activeUid!=uid)null else {
            val owner=uid
            var snapshot by remember(owner){mutableStateOf<CloudLibrarySnapshot?>(null)}
            LaunchedEffect(owner,revision){
                val result=withContext(Dispatchers.IO){
                    if(NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==owner)
                        runCatching{NeroAccountLibraryStore.read(context,owner)?.pending}.getOrNull()
                    else null
                }
                snapshot=if(NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==owner)result else null
            }
            snapshot
        }
    }
}
@Composable internal fun NeroAccountTasteHome(canPlay:Boolean,onQueue:(List<MediaItem>,Int)->Unit,onSearch:(String)->Unit,onOpen:()->Unit){
    val uid by NeroSupabase.activeUid.collectAsState()
    val ready by NeroSupabase.identityReady.collectAsState()
    if(!ready||uid==null)return
    key(uid){
        val owner=requireNotNull(uid)
        val context=LocalContext.current
        val library=rememberNeroTasteLibrary(owner)
        val prefs=remember(owner){dnaPrefs(context,owner)}
        val revision by NeroAccountSync.changes.collectAsState()
        var privacyRevision by remember{mutableIntStateOf(0)}
        val listeningRevision by NeroTasteListening.changes.collectAsState()
        var automatic by remember(owner){mutableStateOf(prefs.getBoolean("home_recommendations",true))}
        DisposableEffect(owner){
            val personal=context.getSharedPreferences("nero_personal",0)
            val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,name->
                if(NeroLocalRecent.isHistoryKey(name)||name?.startsWith("recent_enabled:")==true||name=="include_history"||name=="enabled")privacyRevision++
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            val replay=NeroReplay.prefs(context)
            replay.registerOnSharedPreferenceChangeListener(listener)
            personal.registerOnSharedPreferenceChangeListener(listener)
            onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener);personal.unregisterOnSharedPreferenceChangeListener(listener);replay.unregisterOnSharedPreferenceChangeListener(listener)}
        }
        val allowed=remember(owner,privacyRevision){prefs.getBoolean("include_history",false)&&NeroLocalRecent.enabled(context,owner)}
        val recentRows=remember(owner,revision,privacyRevision,allowed){
            if(allowed&&NeroSupabase.activeUid.value==owner&&NeroSupabase.identityReady.value)history(context).filter{recommendationId(it.id)!=null}else emptyList()
        }
        val recent=remember(recentRows){recentRows.map{it.artist}}
        val dna=remember(library,recent,allowed){
            musicalDna(library?.artists.orEmpty(),library?.favorites.orEmpty().map{it.artist},recent,allowed,neroTasteSavedArtists(library))
        }
        val durationAllowed=remember(owner,privacyRevision,allowed){NeroTasteListening.allowed(context,owner)}
        var day by remember(owner){mutableLongStateOf(NeroReplay.today())}
        LaunchedEffect(owner){while(true){day=NeroReplay.today();delay(30000L)}}
        val emptySnapshot=NeroHomeListeningSnapshot(emptyList(),null)
        val generation=NeroTasteListening.generation
        var heard by remember(owner,durationAllowed,generation){mutableStateOf(emptySnapshot)}
        LaunchedEffect(owner,durationAllowed,listeningRevision,day,generation){
            val result=if(durationAllowed)withContext(Dispatchers.IO){NeroTasteListening.homeSnapshot(context,owner,day)}else emptySnapshot
            heard=if(NeroTasteListening.allowed(context,owner)&&NeroTasteListening.generation==generation)result else emptySnapshot
        }
        val listening=if(durationAllowed)heard.tracks else emptyList()
        val profile=heard.profile?.takeIf{durationAllowed}
        // Once the listening snapshot exists, only explicit library changes can
        // modify its supplementary signals within the day, not raw recent plays.
        val explicitDna=remember(library){
            musicalDna(library?.artists.orEmpty(),library?.favorites.orEmpty().map{it.artist},emptyList(),false,neroTasteSavedArtists(library))
        }
        val homeDna=if(profile!=null)explicitDna else dna
        val seeds=remember(profile,homeDna){neroAdaptiveHomeArtists(profile,homeDna)}
        val styles=remember(profile,homeDna){neroAdaptiveHomeStyles(profile,homeDna)}
        val hidden=rememberHiddenSongs()
        val excluded=remember(library,recentRows,listening){(library?.favorites.orEmpty().map{it.id}+neroTasteSavedTrackIds(library)+recentRows.map{it.id}+listening.map{it.id}).mapNotNull(::recommendationId).toSet()}
        fun active()=NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==owner
        Card(Modifier.fillMaxWidth()){
            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("NERO INTELLIGENCE · PARA VOCÊ",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold)
                Text("Seu gosto, sua música",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                if(seeds.isEmpty()){
                    Text("Curta músicas, siga artistas ou salve álbuns e playlists para personalizar esta área.",style=MaterialTheme.typography.bodySmall)
                }else{
                    Text("Inspirado na biblioteca e nas preferências da sua conta.",style=MaterialTheme.typography.bodySmall)
                    if(styles.isNotEmpty()){
                        Text("Estilos que combinam com você",fontWeight=FontWeight.Medium)
                        LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            items(styles,key={it}){style->AssistChip(onClick={if(active())onSearch(style)},label={Text(style)})}
                        }
                    }
                    Text("Artistas em destaque",fontWeight=FontWeight.Medium)
                    LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        items(seeds,key={nativeArtistKey(it)}){artist->
                            AssistChip(onClick={if(active())onSearch(artist)},label={Text(displayArtistName(artist),maxLines=1,overflow=TextOverflow.Ellipsis)})
                        }
                    }
                }
                if(profile!=null){
                    Text(if(profile.day==day)"Perfil musical atualizado hoje" else "Perfil musical · atualização diária",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
                    Text("Aprendizado diário · consolidação semanal",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Text("Usar histórico e tempo ouvido",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                    Switch(checked=prefs.getBoolean("include_history",false),onCheckedChange={value->if(active()){
                        prefs.edit().putBoolean("include_history",value).apply();if(!value)NeroTasteListening.clear(context,owner)
                        privacyRevision++
                    }})
                }
                if(!durationAllowed)Text("Permita o histórico para aprender com o tempo de escuta. O histórico ou Replay pausado também pausa essa medição.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(listening.isNotEmpty()){
                    Text("Mais ouvidas neste aparelho · últimos 30 dias",fontWeight=FontWeight.Medium)
                    val rows=listening.mapNotNull{musicHitFromRef(OnlineRef("youtube:"+it.id,it.title,it.artist))}.filter{it.id !in hidden}
                    if(rows.isNotEmpty())NeroFocusedListeningRow(rows,canPlay){queue,index->if(active())onQueue(queue,index)}
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Text("Recomendações automáticas na tela inicial",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                    Switch(checked=automatic,onCheckedChange={value->if(active()){prefs.edit().putBoolean("home_recommendations",value).apply();automatic=value}})
                }
                if(automatic&&NativeMusicCatalog.enabled){
                    val saved=remember(library,listening){
                        val heardHits=listening.map{OnlineRef("youtube:"+it.id,it.title,it.artist)}
                        (heardHits.asSequence()+library?.favorites.orEmpty().asSequence()+
                            library?.playlists.orEmpty().asSequence().flatMap{it.songs.asSequence()})
                            .take(600).distinctBy{it.id}.mapNotNull(::musicHitFromRef).take(150).toList()
                    }
                    NeroHomeRecommendations(owner,seeds,excluded,hidden,allowed,durationAllowed,canPlay,onQueue,saved,day)
                }
                OutlinedButton(onClick={if(active())onOpen()},modifier=Modifier.fillMaxWidth()){Text("Explorar meu DNA Musical")}
                Text("Perfil vinculado à conta. Não acessamos sua caixa de e-mail.",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
