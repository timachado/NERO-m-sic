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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

internal fun neroOfficialVideoId(mediaId:String):String? =
    mediaId.takeIf{it.startsWith("youtube:")}?.removePrefix("youtube:")?.takeIf{Regex("[A-Za-z0-9_-]{11}").matches(it)}
internal fun neroOfficialVideoUrl(id:String):String? =
    id.takeIf{Regex("[A-Za-z0-9_-]{11}").matches(it)}?.let{"https://www.youtube.com/embed/"+it+"?autoplay=0&controls=1&playsinline=1&fs=0"}
internal fun neroOfficialReferer(appId:String):String="https://"+appId.lowercase(java.util.Locale.ROOT)

// Official embedded player, no JS bridge, extraction, hidden/background playback,
// altered branding, forced autoplay, or access to protected video streams.
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun NeroOfficialVideoDialog(id:String,onClose:()->Unit){
    val url=neroOfficialVideoUrl(id)?:return
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    val latestClose by rememberUpdatedState(onClose)
    var failed by remember(id){mutableStateOf(false)}
    var attempt by remember(id){mutableIntStateOf(0)}
    fun openOriginal(){
        // User-initiated, standard YouTube URL; never manufacture a replacement video.
        runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.youtube.com/watch?v="+id)))}
        latestClose()
    }
    DisposableEffect(owner){
        val observer=LifecycleEventObserver{_,event->
            if(event==Lifecycle.Event.ON_PAUSE||event==Lifecycle.Event.ON_STOP)latestClose()
        }
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer)}
    }
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Column(Modifier.fillMaxSize().background(Color.Black).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text("YouTube · Player oficial",color=Color.White,modifier=Modifier.weight(1f))
                TextButton(onClick=onClose){Text("Fechar")}
            }
            Text("Toque em reproduzir no vídeo. A reprodução segue as regras e os controles do YouTube.",color=Color.LightGray,style=MaterialTheme.typography.bodySmall)
            if(failed){
                Column(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
                    Text("Não foi possível carregar o player oficial.",color=Color.White)
                    TextButton(onClick={failed=false;attempt++}){Text("Recarregar")}
                }
            }else{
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
                                    val uri=request.url
                                    if(uri.scheme=="https"&&uri.host=="www.youtube.com"&&uri.path=="/embed/"+id)return false
                                    if(request.hasGesture()&&uri.scheme=="https"){
                                        runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,uri))}
                                        latestClose()
                                    }
                                    return true
                                }
                                override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){
                                    if(request.isForMainFrame)failed=true
                                }
                                override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,errorResponse:WebResourceResponse){
                                    if(request.isForMainFrame)failed=true
                                }
                                override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean{
                                    failed=true
                                    return true
                                }
                            }
                            loadUrl(url,mapOf("Referer" to neroOfficialReferer(ctx.packageName)))
                        }},
                        modifier=Modifier.fillMaxWidth().weight(1f),
                        onRelease={view->
                            view.stopLoading()
                            view.onPause()
                            view.removeAllViews()
                            view.destroy()
                        },
                        update={}
                    )
                }
            }
            Text("Se o responsável pelo vídeo não permitir reprodução incorporada, abra no YouTube.",color=Color.LightGray,style=MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick=::openOriginal,modifier=Modifier.fillMaxWidth()){Text("Abrir vídeo no YouTube")}
        }
    }
}
