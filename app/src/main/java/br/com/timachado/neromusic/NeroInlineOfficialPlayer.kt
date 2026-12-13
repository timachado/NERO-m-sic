package br.com.timachado.neromusic

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.RenderProcessGoneDetail
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

// Local HTML with app identity as base URL, as documented by YouTube.
// Official IFrame events are rendered as text locally; no JS-to-native bridge.
internal fun neroInlineVideoHtml(id:String):String?{
    if(!Regex("[A-Za-z0-9_-]{11}").matches(id))return null
    return """
<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>
html,body{margin:0;background:#000;color:#eee;font:14px sans-serif}
#player{display:block;width:100%;height:calc(100vh - 52px);min-height:200px;border:0}
#status{padding:8px;min-height:28px}
</style></head><body>
<div id="player"></div><div id="status" role="status">Carregando player do YouTube...</div>
<script>
var statusNode=document.getElementById('status');
var visibilityObserver=null, playRequested=false;
function startWhenVisible(player){
 if(!('IntersectionObserver' in window)){statusNode.textContent='Toque em reproduzir no vídeo.';return;}
 var frame=player.getIframe();
 visibilityObserver=new IntersectionObserver(function(entries){
  if(playRequested||!entries.some(function(e){return e.isIntersecting&&e.intersectionRatio>0.5;})||document.visibilityState!=='visible')return;
  playRequested=true;visibilityObserver.disconnect();
  statusNode.textContent='Iniciando reprodução...';player.playVideo();
 },{threshold:[0,0.51,1]});
 visibilityObserver.observe(frame);
}
function onYouTubeIframeAPIReady(){
 new YT.Player('player',{videoId:'$id',playerVars:{autoplay:0,controls:1,playsinline:1,fs:0,origin:location.origin},
 events:{onReady:function(e){statusNode.textContent='Player pronto.';startWhenVisible(e.target);},
 onAutoplayBlocked:function(){statusNode.textContent='Toque em reproduzir no vídeo para iniciar.';},
 onError:function(e){var n=Number(e.data);statusNode.textContent='YouTube: erro '+n+'. '+(n===101||n===150?'Incorporação não permitida.':n===153?'Identificação do aplicativo não aceita.':n===100?'Vídeo indisponível.':'Não foi possível reproduzir.');},
 onStateChange:function(e){if(e.data===1)statusNode.textContent='Reproduzindo no YouTube.';else if(e.data===0)statusNode.textContent='Vídeo finalizado.';}}});
}
</script><script src="https://www.youtube.com/iframe_api" onerror="statusNode.textContent='Falha ao conectar ao YouTube.'"></script>
</body></html>
""".trimIndent()
}

// The catalog's song and clip can have different IDs. Never silently replace a song.
internal fun neroClipSearchQuery(title:String,artist:String):String =
    listOf(title.trim().take(65),artist.trim().removeSuffix(" - Topic").take(34))
        .filter{it.isNotBlank()}.joinToString(" ").take(100)

@SuppressLint("SetJavaScriptEnabled")
@Composable internal fun NeroInlineOfficialPlayer(player:Player,mediaId:String,id:String,title:String,artist:String,modifier:Modifier=Modifier,startWithOriginal:Boolean=false,onClose:()->Unit){
    val owner=LocalLifecycleOwner.current
    val close by rememberUpdatedState(onClose)
    var selected by remember(id){mutableStateOf<NativeMusicHit?>(if(startWithOriginal)NativeMusicHit(id,title,artist,0L)else null)}
    val selectedId=selected?.id
    val html=remember(selectedId){selectedId?.let(::neroInlineVideoHtml)}
    var candidates by remember(id){mutableStateOf(emptyList<NativeMusicHit>())}
    var searching by remember(id){mutableStateOf(true)}
    var searchFailed by remember(id){mutableStateOf(false)}
    var searchAttempt by remember(id){mutableIntStateOf(0)}
    LaunchedEffect(id,title,artist,searchAttempt){
        searching=true
        searchFailed=false
        val query=neroClipSearchQuery(title,artist)
        try{
            val result=if(query.length<3)emptyList() else withTimeoutOrNull(20000L){NativeMusicCatalog.searchVideos(query)}
            candidates=result.orEmpty().filter{it.id!=id}.distinctBy{it.id}.take(8)
            searchFailed=result==null
        }catch(e:CancellationException){throw e}catch(_:Exception){candidates=emptyList();searchFailed=true}
        finally{searching=false}
    }
    var paused by remember(player,mediaId){mutableStateOf(!player.playWhenReady&&!player.isPlaying&&player.currentMediaItem?.mediaId==mediaId)}
    var entered by remember(player,mediaId){mutableStateOf(false)}
    var failed by remember(selectedId){mutableStateOf(false)}
    var attempt by remember(selectedId){mutableIntStateOf(0)}
    var foreground by remember(owner){mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(player,mediaId){
        fun refresh(){
            if(player.currentMediaItem?.mediaId!=mediaId){paused=false;close();return}
            paused=!player.playWhenReady&&!player.isPlaying
        }
        val listener=object:Player.Listener{
            override fun onEvents(player:Player,events:Player.Events){refresh()}
        }
        player.addListener(listener);refresh()
        onDispose{player.removeListener(listener)}
    }
    DisposableEffect(owner){
        val observer=LifecycleEventObserver{_,event->
            foreground=owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if(event==Lifecycle.Event.ON_PAUSE||event==Lifecycle.Event.ON_STOP)close()
        }
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer)}
    }
    LaunchedEffect(paused){
        if(paused)entered=true
        else if(entered)close()
    }
    LaunchedEffect(player,mediaId,paused){
        if(!paused){delay(4000L);if(!paused)failed=true}
    }
    BackHandler(onBack=onClose)
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text("NERO Music",style=MaterialTheme.typography.titleLarge,modifier=Modifier.align(Alignment.CenterHorizontally))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
            FilterChip(selected=false,onClick=onClose,label={Text("Música")},leadingIcon={Icon(Icons.Default.MusicNote,null)})
            Spacer(Modifier.width(8.dp))
            FilterChip(selected=true,onClick={},label={Text("Vídeo")},leadingIcon={Icon(Icons.Default.OndemandVideo,null)})
        }
        Text("NERO Video",style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.primary)
        Text(selected?.title?:title,style=MaterialTheme.typography.titleMedium)
        Text(displayArtistName(selected?.artist?:artist),color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(!paused&&!failed){LinearProgressIndicator(Modifier.fillMaxWidth());Text("Pausando o áudio do NERO…")}
        else if(selectedId==null){Text("Escolha um videoclipe. A versão de áudio pode conter apenas a capa.",style=MaterialTheme.typography.bodyMedium)}
        else if(failed||html==null){Text("Não foi possível iniciar o vídeo dentro do NERO. Tente recarregar ou escolha outro resultado.",color=MaterialTheme.colorScheme.error)}
        else if(foreground){
            key(selectedId,attempt){
                AndroidView(
                    factory={ctx->WebView(ctx).apply{
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled=true
                        settings.domStorageEnabled=true
                        // This screen is opened for a selected clip; the official player only attempts playback when visible.
                        settings.mediaPlaybackRequiresUserGesture=false
                        settings.allowFileAccess=false
                        settings.allowContentAccess=false
                        settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.setSupportMultipleWindows(false)
                        webViewClient=object:WebViewClient(){
                            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean{
                                if(!request.isForMainFrame)return false
                                if(request.hasGesture()&&request.url.scheme=="https"){
                                    // Only deliberate official player links, never playback fallback.
                                    if(runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,request.url))}.isSuccess)close()
                                }
                                return true
                            }
                            override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){if(request.isForMainFrame)failed=true}
                            override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,errorResponse:WebResourceResponse){if(request.isForMainFrame)failed=true}
                            override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean{failed=true;return true}
                        }
                        loadDataWithBaseURL(neroOfficialReferer(ctx.packageName)+"/",html,"text/html","UTF-8",null)
                    }},
                    modifier=Modifier.fillMaxWidth().height(300.dp),
                    onRelease={view->view.stopLoading();view.onPause();view.removeAllViews();view.destroy()},
                    update={}
                )
            }
        }
        if(selectedId!=null){
            OutlinedButton(onClick={failed=false;attempt++},enabled=paused,modifier=Modifier.fillMaxWidth()){Text("Recarregar vídeo")}
            TextButton(onClick={selected=null},modifier=Modifier.fillMaxWidth()){Text("Escolher outro videoclipe")}
        }else{
            Text("Clipes relacionados",style=MaterialTheme.typography.titleMedium)
            if(searching){LinearProgressIndicator(Modifier.fillMaxWidth());Text("Buscando videoclipes…")}
            else if(searchFailed){Text("A busca não respondeu.");TextButton(onClick={searchAttempt++}){Text("Tentar novamente")}}
            else if(candidates.isEmpty())Text("Nenhum outro clipe encontrado.")
            candidates.forEach{hit->
                OutlinedButton(onClick={selected=hit},enabled=paused,modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.weight(1f)){Text(hit.title);Text(displayArtistName(hit.artist),style=MaterialTheme.typography.bodySmall)}
                    Icon(Icons.Default.OndemandVideo,null)
                }
            }
            OutlinedButton(onClick={selected=NativeMusicHit(id,title,artist,0L)},enabled=paused,modifier=Modifier.fillMaxWidth()){Text("Reproduzir a versão atual")}
        }
        Text("Reprodução incorporada do YouTube, dentro do NERO. Resultados podem ser versões diferentes; alguns vídeos não permitem incorporação.",style=MaterialTheme.typography.bodySmall)
    }
}
