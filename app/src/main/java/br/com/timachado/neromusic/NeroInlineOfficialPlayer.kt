package br.com.timachado.neromusic

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.Player
import kotlinx.coroutines.delay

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
function onYouTubeIframeAPIReady(){
 new YT.Player('player',{videoId:'$id',playerVars:{autoplay:0,controls:1,playsinline:1,fs:0,origin:location.origin},
 events:{onReady:function(){statusNode.textContent='Toque em reproduzir no vídeo.';},
 onError:function(e){var n=Number(e.data);statusNode.textContent='YouTube: erro '+n+'. '+(n===101||n===150?'Incorporação não permitida.':n===153?'Identificação do aplicativo não aceita.':n===100?'Vídeo indisponível.':'Não foi possível reproduzir.');},
 onStateChange:function(e){if(e.data===1)statusNode.textContent='Reproduzindo no YouTube.';else if(e.data===0)statusNode.textContent='Vídeo finalizado.';}}});
}
</script><script src="https://www.youtube.com/iframe_api" onerror="statusNode.textContent='Falha ao conectar ao YouTube.'"></script>
</body></html>
""".trimIndent()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable internal fun NeroInlineOfficialPlayer(player:Player,mediaId:String,id:String,title:String,artist:String,modifier:Modifier=Modifier,onClose:()->Unit,onNative:()->Unit){
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    val close by rememberUpdatedState(onClose)
    val html=remember(id){neroInlineVideoHtml(id)}
    var paused by remember(player,mediaId){mutableStateOf(false)}
    var entered by remember(player,mediaId){mutableStateOf(false)}
    var failed by remember(id){mutableStateOf(false)}
    var attempt by remember(id){mutableIntStateOf(0)}
    var foreground by remember(owner){mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(player,mediaId){
        fun refresh(){
            if(player.currentMediaItem?.mediaId!=mediaId){paused=false;return}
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
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("NERO Music · Vídeo",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
            TextButton(onClick=onClose){Text("Música")}
        }
        Text(title,style=MaterialTheme.typography.titleMedium)
        Text(displayArtistName(artist),color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Player oficial do YouTube",color=MaterialTheme.colorScheme.primary)
        if(!paused&&!failed){LinearProgressIndicator(Modifier.fillMaxWidth());Text("Pausando o áudio do NERO…")}
        else if(failed||html==null){Text("Não foi possível iniciar o player incorporado. Abra o vídeo no YouTube.",color=MaterialTheme.colorScheme.error)}
        else if(foreground){
            key(id,attempt){
                AndroidView(
                    factory={ctx->WebView(ctx).apply{
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled=true
                        settings.domStorageEnabled=true
                        settings.mediaPlaybackRequiresUserGesture=true
                        settings.allowFileAccess=false
                        settings.allowContentAccess=false
                        settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.setSupportMultipleWindows(false)
                        webViewClient=object:WebViewClient(){
                            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean{
                                if(!request.isForMainFrame)return false
                                if(request.hasGesture()&&request.url.scheme=="https"){
                                    runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,request.url))}
                                    close()
                                }
                                return true
                            }
                            override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){if(request.isForMainFrame)failed=true}
                            override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,errorResponse:WebResourceResponse){if(request.isForMainFrame)failed=true}
                            override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean{failed=true;return true}
                        }
                        loadDataWithBaseURL(neroOfficialReferer(ctx.packageName)+"/",html,"text/html","UTF-8",null)
                    }},
                    modifier=Modifier.fillMaxWidth().height(330.dp),
                    onRelease={view->view.stopLoading();view.onPause();view.removeAllViews();view.destroy()},
                    update={}
                )
            }
        }
        OutlinedButton(onClick={failed=false;attempt++},enabled=paused,modifier=Modifier.fillMaxWidth()){Text("Recarregar vídeo")}
        OutlinedButton(onClick={
            runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.youtube.com/watch?v="+id)))}
            onClose()
        },modifier=Modifier.fillMaxWidth()){Text("Abrir no YouTube")}
        TextButton(onClick=onNative,modifier=Modifier.fillMaxWidth()){Text("Usar player nativo do NERO")}
        Text("Os controles do vídeo são do YouTube. Os vídeos que permitem incorporação podem ser reproduzidos aqui; restrições da origem continuam valendo.",style=MaterialTheme.typography.bodySmall)
    }
}
