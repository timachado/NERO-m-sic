package br.com.timachado.neromusic

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.io.ByteArrayOutputStream
import javax.net.ssl.HttpsURLConnection

internal enum class NeroSharedProvider(val label:String){YOUTUBE("YouTube / YouTube Music"),SPOTIFY("Spotify")}
internal data class NeroIncomingShare(val query:String="",val provider:NeroSharedProvider?=null,val canonicalUrl:String?=null,val videoId:String?=null,val neroLink:String?=null,val unsupportedLink:Boolean=false)
private val sharedUrl=Regex("https?://[^\\s<>\"']+",RegexOption.IGNORE_CASE)
private val youtubeId=Regex("[A-Za-z0-9_-]{11}")
private val spotifyId=Regex("[A-Za-z0-9]{22}")
internal fun neroSharedQuery(value:String):String=
    sharedUrl.replace(value.take(4096)," ").replace(Regex("[\\p{Cc}\\p{Cf}\\s]+")," ").trim().take(100)

internal fun parseNeroIncomingShare(payload:String,ownLink:(String)->String?={null}):NeroIncomingShare{
    val raw=payload.take(4096)
    val links=sharedUrl.findAll(raw).take(12).map{it.value.trimEnd('.',',',')',']','!',';')}.toList()
    val own=links.firstOrNull{ownLink(it)!=null}
    if(own!=null)return NeroIncomingShare(neroLink=own)
    val query=neroSharedQuery(raw)
    for(link in links){
        val uri=runCatching{URI(link)}.getOrNull()?:continue
        if(uri.scheme!="https"||uri.userInfo!=null||uri.port!=-1)continue
        val host=uri.host?.lowercase(java.util.Locale.ROOT)?:continue
        val path=uri.rawPath.orEmpty()
        val parts=path.split('/').filter{it.isNotEmpty()}
        if(host in setOf("youtube.com","www.youtube.com","music.youtube.com","m.youtube.com","youtu.be")){
            val id=when{
                host=="youtu.be"&&parts.size==1->parts[0]
                host!="youtu.be"&&path=="/watch"->uri.rawQuery.orEmpty().split('&').firstOrNull{it.startsWith("v=")}?.removePrefix("v=")
                host!="youtu.be"&&parts.size==2&&parts[0] in setOf("shorts","live")->parts[1]
                else->null
            }
            if(id!=null&&youtubeId.matches(id))return NeroIncomingShare(query,NeroSharedProvider.YOUTUBE,"https://www.youtube.com/watch?v="+id,id)
        }
        if(host=="open.spotify.com"){
            val clean=if(parts.firstOrNull()?.matches(Regex("intl-[a-zA-Z-]{2,12}"))==true)parts.drop(1)else parts
            if(clean.size==2&&clean[0] in setOf("track","album","artist")&&spotifyId.matches(clean[1]))
                return NeroIncomingShare(query,NeroSharedProvider.SPOTIFY,"https://open.spotify.com/"+clean.joinToString("/"))
        }
    }
    return NeroIncomingShare(query=query,unsupportedLink=links.isNotEmpty())
}

// Only resolve canonical allowlisted entity IDs, never arbitrary shared URLs.
// Public metadata only. No account token, redirects, audio import or HTML execution.
private suspend fun spotifySharedTitle(canonical:String):String=withContext(Dispatchers.IO){
    val valid=parseNeroIncomingShare(canonical)
    require(valid.provider==NeroSharedProvider.SPOTIFY&&valid.canonicalUrl==canonical)
    val endpoint="https://open.spotify.com/oembed?url="+URLEncoder.encode(canonical,"UTF-8")
    val connection=URL(endpoint).openConnection() as HttpsURLConnection
    try{
        connection.instanceFollowRedirects=false
        connection.connectTimeout=5000;connection.readTimeout=5000
        connection.setRequestProperty("Accept","application/json")
        require(connection.responseCode==200)
        val bytes=ByteArrayOutputStream()
        connection.inputStream.use{stream->
            val buffer=ByteArray(4096)
            while(true){
                val count=stream.read(buffer);if(count<0)break
                require(bytes.size()+count<=65536)
                bytes.write(buffer,0,count)
            }
        }
        val data=JSONObject(bytes.toString("UTF-8"))
        neroSharedQuery(data.optString("title"))
    }finally{connection.disconnect()}
}
@Composable
internal fun NeroReceiveExternalDialog(payload:String,onClose:()->Unit,onSearch:(String)->Unit){
    val share=remember(payload){parseNeroIncomingShare(payload,ShareLinks::parse)}
    var query by remember(payload){mutableStateOf(share.query)}
    var edited by remember(payload){mutableStateOf(false)}
    var loading by remember(payload){mutableStateOf(share.provider!=null)}
    var failed by remember(payload){mutableStateOf(false)}
    LaunchedEffect(payload){
        if(share.provider==null)return@LaunchedEffect
        try{
            val result=when(share.provider){
                NeroSharedProvider.YOUTUBE->NativeMusicCatalog.sharedTrackQuery(requireNotNull(share.videoId))
                NeroSharedProvider.SPOTIFY->spotifySharedTitle(requireNotNull(share.canonicalUrl))
            }
            val clean=neroSharedQuery(result)
            if(clean.length>=3){if(!edited)query=clean}else failed=true
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
        finally{loading=false}
    }
    AlertDialog(onDismissRequest=onClose,title={Text("Abrir no NERO Music")},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text(share.provider?.let{"Compartilhado de "+it.label}?: "Conteúdo compartilhado",style=MaterialTheme.typography.labelLarge)
                if(loading){LinearProgressIndicator(Modifier.fillMaxWidth());Text("Identificando a música…",style=MaterialTheme.typography.bodySmall)}
                if(failed||share.unsupportedLink)Text("Não foi possível identificar esse link. Informe o nome da música ou do artista.",style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(value=query,onValueChange={edited=true;query=it.take(100)},label={Text("Música ou artista")},singleLine=true,modifier=Modifier.fillMaxWidth())
                Text("Confira o título e busque no catálogo do NERO. Nenhuma música será reproduzida automaticamente.",style=MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton={TextButton(enabled=neroSharedQuery(query).length>=3,onClick={onSearch(neroSharedQuery(query))}){Text("Buscar no NERO")}},
        dismissButton={TextButton(onClick=onClose){Text("Cancelar")}})
}
