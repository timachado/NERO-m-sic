package br.com.timachado.neromusic

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.animateColorAsState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

private const val MAX_LYRICS=MAX_LYRICS_BYTES
internal data class LyricLine(val at:Long?,val text:String)
private val stamp=Regex("\\[(\\d{1,4}):(\\d{2})(?:[.:](\\d{1,3}))?]")
private val offsetTag=Regex("(?i)\\[offset:([+-]?\\d{1,8})]")
private val metadata=Regex("^\\[[A-Za-z]+:.*]$")
internal fun parseLyrics(text:String):List<LyricLine> {
    if(!validLyricText(text))return emptyList()
    val offset=offsetTag.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val timed=mutableListOf<LyricLine>()
    val plain=mutableListOf<LyricLine>()
    for(line in text.removePrefix("\uFEFF").lineSequence().take(5000)){
        val marks=stamp.findAll(line).toList()
        if(marks.isNotEmpty()) {
            val words=stamp.replace(line,"").trim()
            for(mark in marks.take(64)){
                val mins=mark.groupValues[1].toLong();val secs=mark.groupValues[2].toLong()
                if(secs>=60)continue
                val fraction=mark.groupValues[3].padEnd(3,'0').take(3).toLongOrNull()?:0L
                timed.add(LyricLine(((mins*60+secs)*1000+fraction+offset).coerceAtLeast(0),words))
            }
        }else if(line.isNotBlank()&&!metadata.matches(line.trim()))plain.add(LyricLine(null,line.trim()))
    }
    return if(timed.isNotEmpty())timed.sortedBy{it.at}.take(10000) else plain
}
private fun lyricFile(context:Context,key:String)=AtomicFile(File(File(context.filesDir,"lyrics").apply{mkdirs()},key+".txt"))
private fun lyricKey(mediaId:String,title:String,artist:String)=MessageDigest.getInstance("SHA-256")
    .digest((mediaId+"\u0000"+title+"\u0000"+artist).toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}
private fun aiLyricKey(key:String,owner:String)=key+"_ai_"+MessageDigest.getInstance("SHA-256")
    .digest(owner.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
private fun readStoredLyric(context:Context,key:String):String =
    runCatching{lyricFile(context,key).openRead().use{decodeLyricText(readLyricBytes(it))}}.getOrDefault("")
private suspend fun importLyrics(context:Context,uri:Uri,key:String):List<LyricLine> = withContext(Dispatchers.IO){
    require(uri.scheme=="content")
    val resolver=context.contentResolver
    val name=runCatching{resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{cursor->
        if(cursor.moveToFirst())cursor.getString(0)else null
    }}.getOrNull()
    require(acceptedLyricDocument(name,resolver.getType(uri)))
    val bytes=resolver.openInputStream(uri)?.use(::readLyricBytes)?:error("Arquivo indisponível")
    val parsed=parseLyrics(decodeLyricText(bytes))
    require(parsed.any{it.text.isNotBlank()})
    val file=lyricFile(context,key);val stream=file.startWrite()
    try{stream.write(bytes);file.finishWrite(stream)}catch(e:Exception){file.failWrite(stream);throw e}
    parsed
}
@Composable
internal fun LyricsScreen(mediaId:String,title:String,artist:String,position:Long,duration:Long,playing:Boolean,localUri:Uri?,
    onTogglePlay:()->Unit,onSeek:(Long)->Unit,onBack:()->Unit,modifier:Modifier=Modifier){
    val context=LocalContext.current
    val premiumSignal by NeroPlaybackAccess.premium.collectAsState()
    val fullControls=premiumSignal&&NeroPlaybackAccess.allowed()
    val uid by NeroSupabase.activeUid.collectAsState()
    val ready by NeroSupabase.identityReady.collectAsState()
    val key=remember(mediaId,title,artist){lyricKey(mediaId,title,artist)}
    val seconds=(duration+500L)/1000L
    var lines by remember(key,uid,ready){mutableStateOf(emptyList<LyricLine>())}
    var source by remember(key,uid,ready){mutableStateOf<String?>(null)}
    var loading by remember(key,uid,ready){mutableStateOf(true)}
    var notice by remember(key,uid,ready){mutableStateOf<String?>(null)}
    var revision by remember(key){mutableIntStateOf(0)}
    LaunchedEffect(key,uid,ready,localUri,seconds,revision){
        loading=true;lines=emptyList();source=null;notice=null
        try{
            val local=readAvailableLyrics(context,mediaId,title,artist,localUri)
            if(local.first.isNotEmpty()){
                lines=local.first;source=local.second
            }else if(OnlineLyrics.enabled&&seconds>0&&title.isNotBlank()&&artist.isNotBlank()){
                val match=OnlineLyrics.lookup(title,artist,seconds,force=revision>0)
                if(match!=null){
                    lines=parseLyrics(match.text)
                    if(lines.isNotEmpty())source=if(!match.synced&&(kotlin.math.abs(match.seconds-seconds)>2.0||!lyricSameSong(title,artist,match,strict=true)))"LRCLIB · letra da música; pode variar nesta gravação" else "LRCLIB · consulta online"
                    else notice="Nenhuma letra compatível encontrada."
                }else notice="Nenhuma letra compatível com esta gravação."
            }else if(OnlineLyrics.enabled&&seconds<=0)notice="Aguardando os dados da faixa."
            else if(!OnlineLyrics.enabled)notice="Busca online não habilitada nesta versão."
            else notice="Título ou artista não identificado."
        }catch(e:CancellationException){throw e}
        catch(_:LyricsAuthException){notice="O serviço de letras recusou a consulta."}
        catch(_:LyricsRateLimitException){notice="Limite temporário de consultas. Tente mais tarde."}
        catch(_:java.net.SocketTimeoutException){notice="O serviço de letras demorou a responder."}
        catch(_:java.io.IOException){notice="Falha de conexão com o serviço de letras."}
        catch(_:Exception){notice="Não foi possível consultar a letra agora."}
        finally{loading=false}
    }
    val synced=lines.firstOrNull()?.at!=null
    val active=if(synced)activeLyricIndex(lines,position)else -1
    var follow by remember(key){mutableStateOf(true)}
    var focus by remember(key){mutableStateOf(false)}
    val immersive=focus && lines.isNotEmpty() && !loading
    BackHandler(enabled=immersive){focus=false}
    val state=rememberLazyListState()
    LaunchedEffect(active,key,follow,immersive){if(follow&&active>=0&&active<lines.size)state.animateScrollToItem((active-1).coerceAtLeast(0))}
    val backdrop=if(immersive)Modifier.background(Brush.verticalGradient(listOf(
        MaterialTheme.colorScheme.primary.copy(alpha=0.18f),MaterialTheme.colorScheme.background,
        MaterialTheme.colorScheme.secondary.copy(alpha=0.10f)))) else Modifier
    Column(modifier.fillMaxSize().then(backdrop).padding(18.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick={if(immersive)focus=false else onBack()}){Icon(Icons.Default.ArrowBack,if(immersive)"Sair do foco" else "Voltar ao player")}
            Text(if(immersive)title else "Letras",fontSize=if(immersive)17.sp else 24.sp,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
            if(lines.isNotEmpty()&&!loading)TextButton(onClick={focus=!focus}){Text(if(immersive)"Sair do foco" else "Foco")}
            if(OnlineLyrics.enabled)IconButton(enabled=!loading&&seconds>0,onClick={revision++}){Icon(Icons.Default.Refresh,"Atualizar letra")}
        }
        if(!immersive){
        Text(title,fontSize=21.sp,fontWeight=FontWeight.Bold,maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(displayArtistName(artist),color=Color.LightGray)
        Text(when{loading->"Buscando letra…";synced->"Letra sincronizada";lines.isNotEmpty()->"Letra sem sincronização";else->"Letra indisponível"},color=MaterialTheme.colorScheme.secondary,fontSize=12.sp)
        }
        if(synced)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text(if(follow)"Acompanhar música" else "Leitura livre",modifier=Modifier.weight(1f),fontSize=13.sp)
            Switch(checked=follow,onCheckedChange={follow=it})
        }
        source?.let{Text(it,color=Color.LightGray,fontSize=11.sp)}
        if(loading){
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.weight(1f))
            Text("Buscando a letra desta gravação…",color=Color.LightGray)
            Spacer(Modifier.weight(1f))
        }else if(lines.isEmpty()){
            Spacer(Modifier.weight(1f))
            Text(notice?:"Letra indisponível para esta gravação.",color=Color.LightGray)
            Text("Duração identificada: "+if(seconds>0)"${seconds/60}:${(seconds%60).toString().padStart(2,'0')} (${seconds}s)" else "desconhecida",color=Color.LightGray,fontSize=12.sp)
            if(OnlineLyrics.enabled&&seconds>0)TextButton(onClick={revision++}){Text("Tentar novamente")}
            Spacer(Modifier.weight(1f))
        }else{
            LazyColumn(state=state,modifier=Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(vertical=18.dp),verticalArrangement=Arrangement.spacedBy(15.dp)){
                itemsIndexed(lines){index,line->
                    val highlight=index==active
                    val ink by animateColorAsState(if(highlight)MaterialTheme.colorScheme.primary else
                        if(immersive)MaterialTheme.colorScheme.onBackground.copy(alpha=if(synced)0.66f else 0.94f) else Color.LightGray,label="Verso")
                    Text(line.text.ifBlank{"♪"},fontSize=if(immersive){if(highlight)32.sp else 25.sp}else if(highlight)26.sp else 21.sp,lineHeight=if(immersive)39.sp else androidx.compose.ui.unit.TextUnit.Unspecified,fontWeight=if(index==active)FontWeight.Bold else FontWeight.Normal,
                        color=ink,
                        modifier=Modifier.fillMaxWidth().clickable(enabled=fullControls&&line.at!=null&&duration>0){line.at?.let{onSeek(it.coerceIn(0,duration))}})
                }
            }
        }
        Slider(value=if(duration>0)(position.toFloat()/duration).coerceIn(0f,1f)else 0f,onValueChange={if(duration>0)onSeek((it*duration).toLong())},enabled=duration>0&&fullControls)
        FilledIconButton(onClick=onTogglePlay,enabled=mediaId.isNotBlank(),modifier=Modifier.align(Alignment.CenterHorizontally).size(56.dp)){
            Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,"Reproduzir ou pausar")
        }
    }
}

private suspend fun readAvailableLyrics(context:Context,mediaId:String,title:String,artist:String,localUri:Uri?):Pair<List<LyricLine>,String?> = withContext(Dispatchers.IO){
    val key=lyricKey(mediaId,title,artist)
    val manual=readStoredLyric(context,key)
    val imported=parseLyrics(manual)
    if(imported.isNotEmpty())return@withContext imported to "Letra salva no aparelho"
    val owner=NeroSupabase.activeUid.value
    val ai=if(owner!=null&&NeroSupabase.identityReady.value)parseLyrics(readStoredLyric(context,aiLyricKey(key,owner)))else emptyList()
    if(ai.isNotEmpty()&&NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==owner)return@withContext ai to "Letra salva anteriormente por IA"
    val embedded=if(localUri!=null)runCatching{context.contentResolver.openInputStream(localUri)?.use{readEmbeddedLyrics(it)}?.let(::parseLyrics).orEmpty()}.getOrDefault(emptyList())else emptyList()
    embedded to if(embedded.isNotEmpty())"Letra incorporada ao áudio" else null
}

internal suspend fun playerPreviewLyrics(context:Context,mediaId:String,title:String,artist:String,duration:Long,localUri:Uri?):List<LyricLine>{
    val local=readAvailableLyrics(context,mediaId,title,artist,localUri).first
    if(local.isNotEmpty()||!OnlineLyrics.enabled||duration<=0)return local
    return OnlineLyrics.lookup(title,artist,(duration+500L)/1000L)?.let{parseLyrics(it.text)}.orEmpty()
}

// Timed lyrics are sorted by parseLyrics. Return the last matching timestamp,
// including equal timestamps, without scanning the full lyric every player tick.
internal fun activeLyricIndex(lines:List<LyricLine>,position:Long):Int {
    var low=0
    var high=lines.lastIndex
    var result=-1
    while(low<=high){
        val mid=low+(high-low)/2
        val time=lines[mid].at?:Long.MAX_VALUE
        if(time<=position){result=mid;low=mid+1}else high=mid-1
    }
    return result
}
