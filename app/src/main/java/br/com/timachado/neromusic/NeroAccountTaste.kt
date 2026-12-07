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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
            val snapshot by produceState<CloudLibrarySnapshot?>(null,owner,revision){
                val result=withContext(Dispatchers.IO){
                    if(NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==owner)
                        runCatching{NeroAccountLibraryStore.read(context,owner)?.pending}.getOrNull()
                    else null
                }
                if(NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==owner)value=result
            }
            snapshot
        }
    }
}
@Composable internal fun NeroAccountTasteHome(onSearch:(String)->Unit,onOpen:()->Unit){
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
        DisposableEffect(owner){
            val personal=context.getSharedPreferences("nero_personal",0)
            val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,name->
                if(NeroLocalRecent.isHistoryKey(name)||name?.startsWith("recent_enabled:")==true||name=="include_history")privacyRevision++
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            personal.registerOnSharedPreferenceChangeListener(listener)
            onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener);personal.unregisterOnSharedPreferenceChangeListener(listener)}
        }
        val allowed=remember(owner,privacyRevision){prefs.getBoolean("include_history",false)&&NeroLocalRecent.enabled(context,owner)}
        val recent=remember(owner,revision,privacyRevision,allowed){
            if(allowed&&NeroSupabase.activeUid.value==owner&&NeroSupabase.identityReady.value)history(context).filter{recommendationId(it.id)!=null}.map{it.artist}else emptyList()
        }
        val dna=remember(library,recent,allowed){
            musicalDna(library?.artists.orEmpty(),library?.favorites.orEmpty().map{it.artist},recent,allowed,neroTasteSavedArtists(library))
        }
        fun active()=NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==owner
        Card(Modifier.fillMaxWidth()){
            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("NERO INTELLIGENCE · PARA VOCÊ",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold)
                Text("Seu gosto, sua música",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                if(dna.artists.isEmpty()){
                    Text("Curta músicas, siga artistas ou salve álbuns e playlists para personalizar esta área.",style=MaterialTheme.typography.bodySmall)
                }else{
                    Text("Inspirado na biblioteca da sua conta.",style=MaterialTheme.typography.bodySmall)
                    if(dna.styles.isNotEmpty()){
                        Text("Estilos que combinam com você",fontWeight=FontWeight.Medium)
                        LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            items(dna.styles){style->AssistChip(onClick={if(active())onSearch(style)},label={Text(style)})}
                        }
                    }
                    Text("Artistas em destaque",fontWeight=FontWeight.Medium)
                    LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        items(dna.artists.take(6),key={nativeArtistKey(it.name)}){artist->
                            AssistChip(onClick={if(active())onSearch(artist.name)},label={Text(displayArtistName(artist.name),maxLines=1,overflow=TextOverflow.Ellipsis)})
                        }
                    }
                }
                OutlinedButton(onClick={if(active())onOpen()},modifier=Modifier.fillMaxWidth()){Text("Explorar meu DNA Musical")}
                Text("Perfil vinculado à conta. Não acessamos sua caixa de e-mail.",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
