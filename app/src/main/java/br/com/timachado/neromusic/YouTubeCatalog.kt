package br.com.timachado.neromusic

import android.content.Context
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.text.Html
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val videoId=Regex("[A-Za-z0-9_-]{11}")
internal data class YouTubeHit(val id:String,val title:String,val channel:String){
    val thumbnail:String get()="https://i.ytimg.com/vi/$id/mqdefault.jpg"
}
internal object YouTubeCatalog{
    val configured:Boolean get()=BuildConfig.YOUTUBE_ENDPOINT.isNotBlank()
    suspend fun search(context:Context,term:String):List<YouTubeHit>{
        check(configured)
        val user=runCatching{FirebaseAuth.getInstance().currentUser}.getOrNull()
            ?:error("Entre na sua conta NERO Music para consultar o catálogo externo.")
        val token=user.getIdToken(false).await().token?:error("Entre na sua conta NERO Music para consultar o catálogo externo.")
        return withContext(Dispatchers.IO){
            val uri=Uri.parse(BuildConfig.YOUTUBE_ENDPOINT).buildUpon().appendQueryParameter("q",term.take(100)).build()
            val c=URL(uri.toString()).openConnection() as HttpURLConnection
            c.connectTimeout=12000;c.readTimeout=15000;c.instanceFollowRedirects=false
            c.setRequestProperty("Authorization","Bearer "+token)
            c.setRequestProperty("Accept","application/json")
            try{
                if(c.responseCode==429)error("Limite de consultas atingido. Tente mais tarde.")
                check(c.responseCode==200)
                val bytes=c.inputStream.use{input->
                    val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                    while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=512*1024);out.write(buffer,0,n)}
                    out.toByteArray()
                }
                val rows=JSONObject(bytes.toString(Charsets.UTF_8)).getJSONArray("items")
                (0 until minOf(rows.length(),20)).mapNotNull{i->
                    val row=rows.optJSONObject(i)?:return@mapNotNull null
                    val id=row.optString("id");if(!videoId.matches(id))return@mapNotNull null
                    val title=Html.fromHtml(row.optString("title"),Html.FROM_HTML_MODE_LEGACY).toString().take(200)
                    val channel=Html.fromHtml(row.optString("channel"),Html.FROM_HTML_MODE_LEGACY).toString().take(150)
                    if(title.isBlank())null else YouTubeHit(id,title,channel)
                }.distinctBy{it.id}
            }finally{c.disconnect()}
        }
    }
}
// The visible official IFrame player controls playback and its own advertising.
// No native bridge, stream extraction, hidden playback, or navigation fallback.
internal fun neroEmbeddedVideoStartSeconds(positionMs:Long):Long=positionMs.coerceAtLeast(0L).div(1000L).coerceAtMost(Int.MAX_VALUE.toLong())
internal fun neroEmbeddedVideoHtml(id:String,startMs:Long=0L):String?{
    if(!videoId.matches(id))return null
    val start=neroEmbeddedVideoStartSeconds(startMs)
    return """
<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>
html,body{margin:0;background:#000;color:#eee;font:13px sans-serif}
#player{display:block;width:100%;height:calc(100vh - 32px);min-height:200px;border:0}
#status{padding:5px 8px;min-height:20px}
</style></head><body>
<div id="player"></div><div id="status" role="status">Carregando vídeo…</div>
<script>
var statusNode=document.getElementById('status');
var startRequested=false, observer=null, visible=false, officialPlayer=null, videoError=false;
window.neroSnapshot=function(){
 if(!officialPlayer||!officialPlayer.getCurrentTime)return null;
 var data=officialPlayer.getVideoData();
 return {id:data?data.video_id:'',position:officialPlayer.getCurrentTime(),duration:officialPlayer.getDuration(),state:officialPlayer.getPlayerState(),error:videoError};
};
window.neroPlayback=function(play){if(officialPlayer&&officialPlayer.playVideo){if(play)officialPlayer.playVideo();else officialPlayer.pauseVideo();}};
window.neroSeek=function(seconds){if(officialPlayer&&officialPlayer.seekTo)officialPlayer.seekTo(seconds,true);};
function tryStart(player){
 if(startRequested||!visible||document.visibilityState!=='visible')return;
 startRequested=true;if(observer)observer.disconnect();
 statusNode.textContent='Iniciando vídeo…';player.playVideo();
}
function startWhenVisible(player){
 if('IntersectionObserver' in window){
  observer=new IntersectionObserver(function(entries){
   visible=entries.some(function(e){return e.isIntersecting&&e.intersectionRatio>0.5;});
   tryStart(player);
  },{threshold:[0,0.5,0.51,1]});
  observer.observe(player.getIframe());
  document.addEventListener('visibilitychange',function(){tryStart(player);});
 }else{
  visible=true;tryStart(player);
 }
}
function onYouTubeIframeAPIReady(){
 officialPlayer=new YT.Player('player',{videoId:'$id',playerVars:{autoplay:0,controls:1,playsinline:1,start:$start,origin:location.origin},
 events:{onReady:function(e){startWhenVisible(e.target);},
 onAutoplayBlocked:function(){statusNode.textContent='Toque em reproduzir no vídeo.';},
 onError:function(){videoError=true;statusNode.textContent='Vídeo indisponível. Tente novamente ou volte à música.';},
 onStateChange:function(e){if(e.data===1||e.data===2)statusNode.textContent='';else if(e.data===0)statusNode.textContent='Vídeo finalizado.';}}});
}
</script><script src="https://www.youtube.com/iframe_api" onerror="statusNode.textContent='Não foi possível carregar o vídeo.'"></script>
</body></html>
""".trimIndent()
}

// Session owns only the visible official player. Its UI state comes from the
// IFrame API; no JS-to-native bridge, raw media URL, or alternate provider.
internal class NeroEmbeddedVideoSession(val hit:YouTubeHit,val startMs:Long){
    private var attached:WebView?=null
    var positionMs by mutableLongStateOf(startMs.coerceAtLeast(0L))
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    fun attach(view:WebView){attached=view;ready=false;failed=false;playing=false}
    fun detach(view:WebView){if(attached===view){attached=null;playing=false;ready=false}}
    fun refresh(){
        val view=attached?:return
        view.evaluateJavascript("window.neroSnapshot ? window.neroSnapshot() : null"){raw->
            if(attached!==view)return@evaluateJavascript
            val row=runCatching{JSONObject(raw)}.getOrNull()?:return@evaluateJavascript
            if(row.optBoolean("error")){failed=true;return@evaluateJavascript}
            if(row.optString("id")!=hit.id)return@evaluateJavascript
            val duration=row.optDouble("duration",0.0)
            val position=row.optDouble("position",0.0)
            if(!duration.isFinite()||duration<=0||!position.isFinite()||position<0)return@evaluateJavascript
            durationMs=(duration*1000).toLong()
            positionMs=(position*1000).toLong().coerceIn(0L,durationMs)
            playing=row.optInt("state",-1)==1
            ready=true
        }
    }
    fun toggle(){if(ready)attached?.evaluateJavascript("window.neroPlayback("+(!playing)+")",null)}
    fun seek(ms:Long){
        if(ready&&durationMs>0)attached?.evaluateJavascript("window.neroSeek("+(ms.coerceIn(0,durationMs)/1000.0)+")",null)
    }
}

@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun NeroEmbeddedVideoSurface(session:NeroEmbeddedVideoSession,modifier:Modifier=Modifier){
    var failed by remember(session){mutableStateOf(false)}
    var attempt by remember(session){mutableIntStateOf(0)}
    var slow by remember(session,attempt){mutableStateOf(false)}
    val html=remember(session,attempt){neroEmbeddedVideoHtml(session.hit.id,session.positionMs)}
    LaunchedEffect(session,attempt,failed){
        if(failed)return@LaunchedEffect
        var waited=0
        while(true){
            session.refresh()
            delay(400L)
            if(!session.ready){waited+=400;if(waited>=8000)slow=true}
            else slow=false
        }
    }
    Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)){
        if(html==null||failed){
            Text("Não foi possível carregar o vídeo.",color=MaterialTheme.colorScheme.error)
        }else key(session.hit.id,attempt){
            AndroidView(factory={ctx->
                WebView(ctx).apply{
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled=true
                    settings.domStorageEnabled=true
                    settings.allowFileAccess=false
                    settings.allowContentAccess=false
                    settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.mediaPlaybackRequiresUserGesture=false
                    settings.setSupportMultipleWindows(false)
                    webViewClient=object:WebViewClient(){
                        override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean=request.isForMainFrame
                        override fun onReceivedError(view:WebView,request:WebResourceRequest,error:android.webkit.WebResourceError){
                            if(request.isForMainFrame)failed=true
                        }
                        override fun onRenderProcessGone(view:WebView,detail:android.webkit.RenderProcessGoneDetail):Boolean{
                            session.detach(view);failed=true
                            return true
                        }
                    }
                    session.attach(this)
                    loadDataWithBaseURL("https://br.com.timachado.neromusic/",html,"text/html","UTF-8",null)
                }
            },modifier=Modifier.fillMaxWidth().height(280.dp),onReset=null,onRelease={view->session.detach(view);view.stopLoading();view.onPause();view.removeAllViews();view.destroy()})
        }
        if(html!=null&&(failed||slow||session.failed))TextButton(onClick={failed=false;attempt++},modifier=Modifier.align(Alignment.End)){Text("Recarregar vídeo")}
    }
}

@Composable
internal fun YouTubePlayerScreen(hit:YouTubeHit,onBack:()->Unit){
    val context=LocalContext.current
    val lifecycle=(context as? LifecycleOwner)?.lifecycle
    val close by rememberUpdatedState(onBack)
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)close()}
        lifecycle?.addObserver(observer)
        onDispose{lifecycle?.removeObserver(observer)}
    }
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick=onBack){Icon(Icons.Default.ArrowBack,"Voltar")}
            Text("NERO Music · Vídeo musical",fontSize=20.sp)
        }
        AndroidView(factory={ctx->
            WebView(ctx).apply{
                settings.javaScriptEnabled=true
                settings.domStorageEnabled=true
                settings.allowFileAccess=false
                settings.allowContentAccess=false
                settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // This screen is opened by an explicit tap on Vídeo.
                settings.mediaPlaybackRequiresUserGesture=false
                webViewClient=object:WebViewClient(){
                    override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                        if(!request.isForMainFrame)return false
                        val uri=request.url
                        return uri.scheme!="https"||uri.host !in setOf("www.youtube.com","m.youtube.com","youtube.com","music.youtube.com")
                    }
                }
                val id=hit.id
                require(videoId.matches(id))
                loadDataWithBaseURL("https://br.com.timachado.neromusic/",
                    "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><meta name='referrer' content='strict-origin-when-cross-origin'></head><body style='margin:0;background:black'><iframe style='border:0;width:100%;height:100vh;min-height:200px' src='https://www.youtube.com/embed/$id?playsinline=1&amp;autoplay=1' allow='autoplay; encrypted-media; picture-in-picture' referrerpolicy='strict-origin-when-cross-origin'></iframe></body></html>",
                    "text/html","UTF-8",null)
            }
        },modifier=Modifier.fillMaxWidth().height(240.dp),onReset=null,onRelease={view->view.stopLoading();view.destroy()})
        Text(hit.title,fontSize=21.sp)
        Text(hit.channel)
        Text("Reproduza no player incorporado do YouTube. A disponibilidade depende do vídeo e da região.",fontSize=12.sp)
    }
}

@Composable
internal fun YouTubeWebSearchScreen(query:String,onBack:()->Unit){
    val context=LocalContext.current
    val lifecycle=(context as? LifecycleOwner)?.lifecycle
    val close by rememberUpdatedState(onBack)
    var failed by remember(query){mutableStateOf(false)}
    var reload by remember(query){mutableIntStateOf(0)}
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)close()}
        lifecycle?.addObserver(observer)
        onDispose{lifecycle?.removeObserver(observer)}
    }
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick=onBack){Icon(Icons.Default.ArrowBack,"Voltar à busca NERO")}
            Text("NERO Music · "+query,fontSize=18.sp,modifier=Modifier.weight(1f),maxLines=1)
        }
        Text("Página externa do YouTube integrada ao NERO Music. Use os controles da página.",fontSize=12.sp)
        if(failed){
            Text("A página não carregou. Verifique a conexão ou tente novamente.")
            TextButton(onClick={failed=false;reload++}){Text("Tentar novamente")}
        }
        key(query,reload){
            AndroidView(factory={ctx->
                WebView(ctx).apply{
                    settings.javaScriptEnabled=true
                    settings.domStorageEnabled=true
                    settings.allowFileAccess=false
                    settings.allowContentAccess=false
                    settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.mediaPlaybackRequiresUserGesture=true
                    settings.setSupportMultipleWindows(false)
                    webViewClient=object:WebViewClient(){
                        override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                            if(!request.isForMainFrame)return false
                            val u=request.url
                            return u.scheme!="https"||u.host !in setOf("m.youtube.com","www.youtube.com","music.youtube.com","youtube.com")
                        }
                        override fun onReceivedError(view:WebView,request:WebResourceRequest,error:android.webkit.WebResourceError){
                            if(request.isForMainFrame)failed=true
                        }
                    }
                    loadUrl(Uri.parse("https://m.youtube.com/results").buildUpon().appendQueryParameter("search_query",query+" música").build().toString())
                }
            },modifier=Modifier.weight(1f).fillMaxWidth(),onReset=null,onRelease={view->view.stopLoading();view.destroy()})
        }
    }
}
