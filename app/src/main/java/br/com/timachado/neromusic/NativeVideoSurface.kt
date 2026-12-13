package br.com.timachado.neromusic

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout

@Composable
internal fun SingleChoiceMode(videoMode:Boolean,onToggle:()->Unit,enabled:Boolean){
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        FilterChip(selected=!videoMode,enabled=enabled,onClick={if(videoMode)onToggle()},label={Text("Música")},leadingIcon={Icon(Icons.Default.MusicNote,null)})
        FilterChip(selected=videoMode,enabled=enabled,onClick={if(!videoMode)onToggle()},label={Text("Vídeo")},leadingIcon={Icon(Icons.Default.OndemandVideo,null)})
    }
}
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun NativeVideoSurface(player:Player,modifier:Modifier=Modifier){
    AndroidView(
        factory={context->PlayerView(context).apply{
            useController=false
            resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShutterBackgroundColor(AndroidColor.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            this.player=player
        }},
        modifier=modifier,
        onRelease={view->view.player=null},
        update={view->if(view.player!==player)view.player=player}
    )
}

// Observe actual player state; playWhenReady alone is not evidence of playback.
@Composable
internal fun NeroVideoRecovery(player:Player,expectedId:String,quality:Int,onAudio:()->Unit){
    val diagnostic by NeroVideoDiagnostics.current.collectAsState()
    val detail=diagnostic?.takeIf{it.mediaId==expectedId&&it.quality==quality}
    var state by remember(player){mutableIntStateOf(player.playbackState)}
    var matches by remember(player,expectedId,quality){mutableStateOf(false)}
    var attempt by remember(player,expectedId,quality){mutableIntStateOf(0)}
    var requested by remember(player){mutableStateOf(player.playWhenReady)}
    var openingOfficial by remember(player,expectedId,quality){mutableStateOf(false)}
    var officialOpen by remember(player,expectedId,quality){mutableStateOf(false)}
    val deadline by NeroSleepTimer.deadline.collectAsState()
    val youtubeId=neroOfficialVideoId(expectedId)
    val officialAllowed=matches&&youtubeId!=null&&deadline==null&&!TogetherFollowerPlayback.ownsCurrentMedia(expectedId)
    LaunchedEffect(openingOfficial,requested,officialAllowed){
        if(openingOfficial&&officialAllowed&&!requested){openingOfficial=false;officialOpen=true}
        else if(!officialAllowed)openingOfficial=false
    }
    LaunchedEffect(officialOpen,requested,officialAllowed){
        if(officialOpen&&(requested||!officialAllowed))officialOpen=false
    }
    if(officialOpen&&officialAllowed&&!requested&&youtubeId!=null){
        NeroOfficialVideoDialog(youtubeId,onClose={officialOpen=false;openingOfficial=false})
    }
    DisposableEffect(player,expectedId,quality){
        fun refresh(){
            val item=player.currentMediaItem
            matches=item!=null&&item.mediaId==expectedId&&item.isNeroVideo()&&item.videoQuality()==quality
            state=player.playbackState
            requested=player.playWhenReady
        }
        val listener=object:Player.Listener{
            override fun onEvents(player:Player,events:Player.Events){refresh()}
        }
        player.addListener(listener);refresh()
        onDispose{player.removeListener(listener)}
    }
    var stalled by remember(player,expectedId,quality,state,attempt,matches){mutableStateOf(false)}
    LaunchedEffect(player,expectedId,quality,state,attempt,matches){
        if(matches&&state==Player.STATE_BUFFERING){delay(25000L);stalled=true}
    }
    if(!matches)return
    if(state==Player.STATE_BUFFERING||state==Player.STATE_IDLE){
        Column(Modifier.fillMaxWidth().padding(horizontal=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Text(if(state==Player.STATE_IDLE)detail?.reason?.label?:"Não foi possível iniciar o vídeo." else if(stalled)"O vídeo está demorando para carregar." else "Carregando vídeo…",style=MaterialTheme.typography.bodySmall,color=Color.LightGray)
            if(state==Player.STATE_IDLE&&detail!=null){
                Text("Diagnóstico: "+detail.report,style=MaterialTheme.typography.labelSmall,color=Color.LightGray)
            }else if(stalled){
                Text("Diagnóstico: VIDEO_BUFFER_TIMEOUT",style=MaterialTheme.typography.labelSmall,color=Color.LightGray)
            }
            if(stalled||state==Player.STATE_IDLE){
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    TextButton(onClick={attempt++;retryNeroVideo(player,expectedId,quality)}){Text("Tentar novamente")}
                    TextButton(onClick=onAudio){Text("Voltar para música")}
                }
                if(youtubeId!=null){
                    TextButton(enabled=officialAllowed&&!openingOfficial,onClick={
                        if(!officialAllowed||!player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))return@TextButton
                        // Explicit alternate playback, with the native player paused first.
                        player.pause()
                        openingOfficial=true
                    }){Text(if(openingOfficial)"Preparando player oficial…" else "Assistir no player oficial do YouTube")}
                    Text("O player oficial usa conexão direta com o YouTube e mantém seus controles e regras.",style=MaterialTheme.typography.labelSmall,color=Color.LightGray)
                    if(deadline!=null)Text("Encerre o temporizador para usar o player oficial.",style=MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private tailrec fun findActivity(context:Context):Activity?=when(context){
    is Activity->context
    is ContextWrapper->if(context.baseContext===context)null else findActivity(context.baseContext)
    else->null
}
@Composable
internal fun ClipQualityMenu(quality:Int,onQuality:(Int)->Unit,enabled:Boolean=true,onExpandedChange:(Boolean)->Unit={}){
    var expanded by remember{mutableStateOf(false)}
    Box{
        TextButton(onClick={expanded=true;onExpandedChange(true)},enabled=enabled){
            Icon(Icons.Default.HighQuality,null)
            Spacer(Modifier.width(6.dp))
            Text(if(quality==0)"Auto (até 720p)" else "Até "+quality+"p")
        }
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false;onExpandedChange(false)}){
            listOf(0,360,480,720,1080).forEach{q->
                DropdownMenuItem(text={Text(if(q==0)"Auto (até 720p)" else "Até "+q+"p")},onClick={expanded=false;onExpandedChange(false);if(q!=quality)onQuality(q)},leadingIcon={if(q==quality)Icon(Icons.Default.Check,null)})
            }
        }
    }
}
@Composable
internal fun FullscreenClip(player:Player,title:String,artist:String,position:Long,duration:Long,playing:Boolean,quality:Int,error:String?,onQuality:(Int)->Unit,onSeek:(Long)->Unit,onToggle:()->Unit,onPrevious:()->Unit,onNext:()->Unit,onClose:()->Unit,onAudio:()->Unit,pipSupported:Boolean=false,onPip:()->Unit={},favorite:Boolean=false,canFavorite:Boolean=false,onFavorite:()->Unit={},fullControls:Boolean=true,nextAvailable:Boolean=true,expectedMediaId:String=""){
    val context=LocalContext.current
    val activity=remember(context){findActivity(context)}
    DisposableEffect(activity){
        val prior=activity?.requestedOrientation
        val window=activity?.window
        val bars=window?.let{WindowCompat.getInsetsController(it,it.decorView)}
        val behavior=bars?.systemBarsBehavior
        val insets=window?.let{androidx.core.view.ViewCompat.getRootWindowInsets(it.decorView)}
        val statusVisible=insets?.isVisible(WindowInsetsCompat.Type.statusBars())?:true
        val navVisible=insets?.isVisible(WindowInsetsCompat.Type.navigationBars())?:true
        activity?.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        bars?.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose{
            if(behavior!=null)bars?.systemBarsBehavior=behavior
            if(statusVisible)bars?.show(WindowInsetsCompat.Type.statusBars())else bars?.hide(WindowInsetsCompat.Type.statusBars())
            if(navVisible)bars?.show(WindowInsetsCompat.Type.navigationBars())else bars?.hide(WindowInsetsCompat.Type.navigationBars())
            if(prior!=null)activity?.requestedOrientation=prior
        }
    }
    BackHandler(onBack=onClose)
    var seek by remember(title,artist,fullControls){mutableStateOf<Float?>(null)}
    var controlsVisible by remember{mutableStateOf(false)}
    var interaction by remember{mutableIntStateOf(0)}
    var qualityOpen by remember{mutableStateOf(false)}
    val show=controlsVisible||!playing||error!=null||seek!=null||qualityOpen
    fun keepControls(){controlsVisible=true;interaction++}
    LaunchedEffect(controlsVisible,playing,error,seek!=null,qualityOpen,interaction){
        if(controlsVisible&&playing&&error==null&&seek==null&&!qualityOpen){delay(4000);controlsVisible=false}
    }
    Box(Modifier.fillMaxSize().background(Color.Black)){
        NativeVideoSurface(player,Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().clickable(interactionSource=remember{MutableInteractionSource()},indication=null,onClickLabel=if(show)"Ocultar controles" else "Mostrar controles"){if(playing&&error==null){controlsVisible=!controlsVisible;interaction++}else keepControls()})
        Box(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal=32.dp)){
            NeroVideoRecovery(player,expectedMediaId,quality,onAudio)
        }
        if(show){
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha=.65f)).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick=onClose){Icon(Icons.Default.FullscreenExit,"Sair da tela cheia")}
            Column(Modifier.weight(1f)){
                Text(title,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(displayArtistName(artist),maxLines=1,overflow=TextOverflow.Ellipsis,color=Color.LightGray,style=MaterialTheme.typography.bodySmall)
            }
            ClipQualityMenu(quality,{keepControls();onQuality(it)},onExpandedChange={qualityOpen=it;keepControls()})
            IconButton(enabled=canFavorite,onClick={keepControls();onFavorite()}){Icon(if(favorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,if(favorite)"Descurtir música" else "Curtir música",tint=if(favorite)MaterialTheme.colorScheme.primary else  Color.White)}
            if(pipSupported)IconButton(onClick=onPip){Icon(Icons.Default.PictureInPictureAlt,"Janela flutuante")}
            IconButton(onClick=onAudio){Icon(Icons.Default.MusicNote,"Voltar para música")}
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha=.65f)).padding(horizontal=20.dp),horizontalAlignment=Alignment.CenterHorizontally){
            if(error!=null){Text("Vídeo indisponível nesta qualidade.",color=Color.LightGray);TextButton(onClick=onAudio){Text("Voltar para música")}}
            Slider(value=seek?:if(duration>0)(position.toFloat()/duration).coerceIn(0f,1f)else 0f,onValueChange={if(fullControls){seek=it;keepControls()}},onValueChangeFinished={if(fullControls)seek?.let{onSeek((it*duration).toLong())};seek=null;keepControls()},enabled=duration>0&&fullControls,colors=SliderDefaults.colors(disabledThumbColor=Color.White,disabledActiveTrackColor=Color.White,disabledInactiveTrackColor=Color.White.copy(alpha=.25f)))
            val relativeSeek=fullControls&&duration>0L&&canNeroSeekTenSeconds(player,expectedMediaId)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                IconButton(enabled=fullControls,onClick={keepControls();onPrevious()}){Icon(Icons.Default.SkipPrevious,"Anterior",tint=if(fullControls)Color.White else Color.White.copy(alpha=.32f))}
                IconButton(enabled=relativeSeek,onClick={keepControls();neroSeekTenSeconds(player,expectedMediaId,false)}){Icon(Icons.Default.Replay10,"Retroceder 10 segundos",tint=if(relativeSeek)Color.White else Color.White.copy(alpha=.32f))}
                FilledIconButton(onClick={keepControls();onToggle()}){Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,"Reproduzir ou pausar")}
                IconButton(enabled=relativeSeek,onClick={keepControls();neroSeekTenSeconds(player,expectedMediaId,true)}){Icon(Icons.Default.Forward10,"Adiantar 10 segundos",tint=if(relativeSeek)Color.White else Color.White.copy(alpha=.32f))}
                IconButton(enabled=nextAvailable,onClick={keepControls();onNext()}){Icon(Icons.Default.SkipNext,"Próximo",tint=if(nextAvailable)Color.White else Color.White.copy(alpha=.32f))}
            }
        }
        }
    }
}
