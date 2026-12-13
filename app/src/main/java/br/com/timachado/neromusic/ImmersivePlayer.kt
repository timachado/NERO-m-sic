package br.com.timachado.neromusic

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.clickable
import androidx.media3.common.MediaItem
import androidx.compose.foundation.layout.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object NeroSleepTimer{
    private val state=MutableStateFlow<Long?>(null)
    val deadline=state.asStateFlow()
    fun start(minutes:Int){require(minutes in 1..120);state.value=SystemClock.elapsedRealtime()+minutes*60000L}
    fun cancel(){state.value=null}
}
private fun clock(ms:Long):String{val sec=(ms.coerceAtLeast(0)/1000);return "%d:%02d".format(sec/60,sec%60)}
@Composable
internal fun ImmersivePlayer(
    track:Track?,remoteCover:String?=null,title:String,artist:String,position:Long,duration:Long,playing:Boolean,favorite:Boolean,
    shuffle:Boolean,repeat:Int,ready:Boolean,error:String?,canSave:Boolean,onSave:()->Unit,
    onClose:()->Unit,onFavorite:()->Unit,onSeek:(Long)->Unit,onPlayPause:()->Unit,onPrevious:()->Unit,onNext:()->Unit,
    onShuffle:()->Unit,onRepeat:()->Unit,onLyrics:()->Unit,onQueue:()->Unit,onEqualizer:()->Unit,onRadio:()->Unit,
    canRadio:Boolean=track!=null,radioBusy:Boolean=false,autoplay:Boolean=false,onToggleAutoplay:()->Unit={},
    shareRef:OnlineRef?=null,mediaId:String="",origin:PlaybackOrigin?=null,onOriginClick:(PlaybackOrigin)->Unit={},onOpenAlbum:(NativeCollection)->Unit={},onExploreArtist:(String)->Unit={},onRelatedQueue:(List<MediaItem>,Int)->Unit={_,_->},videoPlayer:Player?=null,videoMode:Boolean=false,canVideo:Boolean=false,onVideoToggle:()->Unit={},videoQuality:Int=0,onVideoQuality:(Int)->Unit={},pipSupported:Boolean=false,onPip:()->Unit={},offlineTrack:OpenTrack?=null,offlineState:OfflineState=OfflineState(),onOfflineSave:(OpenTrack)->Unit={},onOfflineOpen:()->Unit={},onNativeSave:(NativeMusicHit)->Unit={},modifier:Modifier=Modifier,onRetry:()->Unit=onPlayPause,nextAvailable:Boolean=ready,savedPlaylists:List<String> = emptyList()
){
    val premiumSignal by NeroPlaybackAccess.premium.collectAsState()
    val fullControls=premiumSignal&&NeroPlaybackAccess.allowed()
    val premiumOffer=LocalNeroPremiumOffer.current
    var fullscreen by rememberSaveable{mutableStateOf(false)}
    val clipId=neroOfficialVideoId(mediaId)
    val clipDeadline by NeroSleepTimer.deadline.collectAsState()
    val clipAllowed=clipId!=null&&videoPlayer!=null&&clipDeadline==null&&!TogetherFollowerPlayback.ownsCurrentMedia(mediaId)
    var clipOpen by remember(mediaId){mutableStateOf(false)}
    var clipDismissed by remember(mediaId){mutableStateOf(false)}
    var clipStartsWithOriginal by remember(mediaId){mutableStateOf(false)}
    var clipWasPlaying by remember(mediaId){mutableStateOf(false)}
    fun openDedicatedClip(original:Boolean){
        val p=videoPlayer?:return
        if(!clipAllowed||p.currentMediaItem?.mediaId!=mediaId||!p.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))return
        clipWasPlaying=p.playWhenReady
        p.pause()
        fullscreen=false
        clipStartsWithOriginal=original
        clipOpen=true
    }
    LaunchedEffect(mediaId,videoMode,clipAllowed,clipDismissed){
        if(videoMode&&clipAllowed&&!clipDismissed)openDedicatedClip(true)
    }
    LaunchedEffect(videoMode){if(!videoMode)fullscreen=false}
    if(clipOpen&&clipAllowed&&clipId!=null&&videoPlayer!=null){
        val clipStudio=LocalNeroStudioSettings.current
        MaterialTheme(colorScheme=clipStudio.palette().scheme()){
            NeroInlineOfficialPlayer(videoPlayer,mediaId,clipId,title,artist,modifier,
                startWithOriginal=clipStartsWithOriginal,expectedDurationSeconds=(duration/1000L).coerceAtLeast(0L),
                onClose={
                    clipOpen=false
                    clipDismissed=true
                    if(videoPlayer.currentMediaItem?.mediaId==mediaId){
                        if(videoMode)onVideoToggle()
                        else if(clipWasPlaying&&videoPlayer.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))videoPlayer.play()
                    }
                },
                onInterrupted={clipOpen=false;clipDismissed=true})
        }
        return
    }
    LaunchedEffect(clipAllowed){if(!clipAllowed)clipOpen=false}
    if(fullscreen&&videoMode&&videoPlayer!=null){
        FullscreenClip(videoPlayer,title,artist,position,duration,playing,videoQuality,error,onVideoQuality,onSeek,onPlayPause,onPrevious,onNext,onClose={fullscreen=false},onAudio={fullscreen=false;onVideoToggle()},pipSupported=pipSupported,onPip=onPip,favorite=favorite,canFavorite=canSave,onFavorite=onFavorite,fullControls=fullControls,nextAvailable=nextAvailable,expectedMediaId=mediaId)
        return
    }
    val studio=LocalNeroStudioSettings.current
    val appearance=studio.theme
    // Static themes need no cover-color loading while a video prepares.
    val tones=if(!videoMode&&(appearance==NeroPlayerTheme.AURORA||appearance==NeroPlayerTheme.CHAMELEON)||appearance==NeroPlayerTheme.CHAMELEON)rememberPlayerTones(track,remoteCover)else Color(appearance.panel)
    val palette=studio.palette(tone=tones)
    val neon=Color(palette.primary)
    val aqua=Color(palette.secondary)
    val panel=Color(palette.panel)
    val deadline by NeroSleepTimer.deadline.collectAsState()
    var remaining by remember(deadline){mutableLongStateOf((deadline?.minus(SystemClock.elapsedRealtime())?:0L).coerceAtLeast(0))}
    var showTimer by remember{mutableStateOf(false)}
    var showMore by remember{mutableStateOf(false)}
    var showTempoPitch by remember(mediaId,videoMode){mutableStateOf(false)}
    LaunchedEffect(fullControls){if(!fullControls)showTempoPitch=false}
    if(showTempoPitch&&fullControls&&videoPlayer!=null&&!videoMode)NeroTempoPitchDialog(videoPlayer,mediaId,onClose={showTempoPitch=false})
    val castContext=androidx.compose.ui.platform.LocalContext.current
    val tvVolumeState by NeroWvcVolume.state.collectAsState()
    LaunchedEffect(playing){if(BuildConfig.NERO_TV_EXPERIMENT&&playing)NeroWvcVolume.clear()}

    var showDevices by remember{mutableStateOf(false)}
    var castBusy by remember{mutableStateOf(false)}
    val castScope=rememberCoroutineScope()
    val currentCastId by rememberUpdatedState(mediaId)
    if(showDevices)NeroDeviceSheet(title,artist,playing,canCast=BuildConfig.NERO_TV_EXPERIMENT&&ready&&!castBusy,onCast={
        showDevices=false
        when{
            !BuildConfig.NERO_TV_EXPERIMENT||castBusy->Unit
            !NeroWebVideoCaster.available(castContext)->{
                android.widget.Toast.makeText(castContext,"Instale o Web Video Caster para transmitir à TV.",android.widget.Toast.LENGTH_LONG).show()
                runCatching{castContext.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("market://details?id="+NeroWebVideoCaster.PACKAGE_NAME)))}
                    .onFailure{runCatching{castContext.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("https://play.google.com/store/apps/details?id="+NeroWebVideoCaster.PACKAGE_NAME)))}}
            }
            else->{
                val requestedId=mediaId
                castBusy=true
                android.widget.Toast.makeText(castContext,"Preparando a faixa em MP4 para a TV…",android.widget.Toast.LENGTH_SHORT).show()
                castScope.launch{
                    try{
                        val source=kotlinx.coroutines.withTimeoutOrNull(20000L){
                            NeroWebVideoCaster.prepareTvSource(requestedId,title,artist)
                        }
                        if(currentCastId!=requestedId)return@launch
                        if(source==null){
                            android.widget.Toast.makeText(castContext,"A faixa não possui versão MP4 compatível disponível.",android.widget.Toast.LENGTH_LONG).show()
                        }else if(!NeroWebVideoCaster.handoffTv(castContext,requestedId,title,source)){
                            android.widget.Toast.makeText(castContext,"Não foi possível abrir o Web Video Caster.",android.widget.Toast.LENGTH_LONG).show()
                        }else{
                            // The external app accepted the Android handoff.
                            // No remote PLAYING callback is exposed by the WVC integration.
                            // Pause only this same local item, never a newly selected track.
                            videoPlayer?.let{local->
                                if(local.currentMediaItem?.mediaId==requestedId&&local.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)){
                                    local.pause()
                                }
                            }
                        }
                    }catch(e:CancellationException){throw e}catch(_:Exception){
                        android.widget.Toast.makeText(castContext,"Não foi possível preparar a mídia compatível. A reprodução continua no NERO.",android.widget.Toast.LENGTH_LONG).show()
                    }finally{castBusy=false}
                }
            }
        }
    },onClose={showDevices=false})
    val nativeHit=shareRef?.let(::musicHitFromRef)?.takeIf{NativeMusicCatalog.enabled}
    val hiddenSongs=rememberHiddenSongs()
    val preferenceUid by NeroSupabase.activeUid.collectAsState()
    val preferenceReady by NeroSupabase.identityReady.collectAsState()
    var showStudio by remember(preferenceUid){mutableStateOf(false)}
    if(showStudio&&preferenceReady)preferenceUid?.let{owner->NeroStudioDialog(owner,onClose={showStudio=false})}
    val preferenceScope=rememberCoroutineScope()
    var downloadInfo by remember(mediaId){mutableStateOf(false)}
    if(downloadInfo)AlertDialog(onDismissRequest={downloadInfo=false},title={Text("Ouvir offline")},text={Text(if(track!=null)"Este arquivo já está no aparelho. Você pode ouvi-lo sem internet." else "Esta música está disponível para ouvir online.")},confirmButton={TextButton(onClick={downloadInfo=false}){Text("Entendi")}})
    var sharing by remember(title,artist){mutableStateOf(false)}
    if(sharing)TrackShareDialog(title,artist,shareRef,remoteCover,onClose={sharing=false})
    var seekPreview by remember(title,artist,track?.id,fullControls){mutableStateOf<Float?>(null)}
    LaunchedEffect(deadline){
        val end=deadline?:return@LaunchedEffect
        while(true){remaining=(end-SystemClock.elapsedRealtime()).coerceAtLeast(0);if(remaining==0L)break;delay(1000)}
    }
    if(showTimer)AlertDialog(onDismissRequest={showTimer=false},title={Text("Temporizador de sono")},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text("Pausa o áudio após o intervalo escolhido, enquanto o serviço estiver ativo.")
                if(deadline!=null)Text("Restante: "+clock(remaining),color=neon)
                listOf(10,15,30,45,60,90).forEach{minutes->
                    TextButton(enabled=ready,onClick={NeroSleepTimer.start(minutes);showTimer=false},modifier=Modifier.fillMaxWidth()){Text("$minutes minutos")}
                }
            }
        },confirmButton={TextButton(onClick={showTimer=false}){Text("Fechar")}},
        dismissButton={if(deadline!=null)TextButton(onClick={NeroSleepTimer.cancel();showTimer=false}){Text("Cancelar timer")}})
    MaterialTheme(colorScheme=palette.scheme()){
    BoxWithConstraints(modifier.fillMaxSize().background(Color(palette.background))){
        if(studio.showAtmosphere)NeroAuroraBackdrop(if(appearance==NeroPlayerTheme.AURORA||appearance==NeroPlayerTheme.CHAMELEON)tones else androidx.compose.ui.graphics.lerp(panel,aqua,.24f),playing&&!videoMode,Modifier.matchParentSize(),primary=neon,secondary=aqua)
        val compact=maxHeight<780.dp
        val narrowControls=maxWidth<380.dp
        val coverSize=minOf(maxWidth-36.dp,480.dp).coerceAtLeast(1.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(if(compact)6.dp else 9.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick=onClose){Icon(Icons.Default.KeyboardArrowDown,"Minimizar player")}
                Column(Modifier.weight(1f).then(if(origin!=null)Modifier.clickable{onOriginClick(origin)}else Modifier),horizontalAlignment=Alignment.CenterHorizontally){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("NER",fontSize=22.sp,fontWeight=FontWeight.ExtraBold,color=Color.White)
                        Icon(Icons.Default.PlayCircle,"O",tint=neon,modifier=Modifier.size(23.dp))
                        Text(" Music",fontSize=20.sp,color=Color.White)
                    }
                    Text(origin?.caption?:"Tocando agora",fontSize=12.sp,color=aqua,fontWeight=FontWeight.Medium)
                    Text(if(error!=null)"Falha na reprodução" else origin?.displayName?:if(playing)"Reproduzindo" else "Pausado",fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                Box{
                    IconButton(onClick={showMore=true}){Icon(Icons.Default.MoreVert,"Mais opções")}
                    DropdownMenu(expanded=showMore,onDismissRequest={showMore=false}){
                        DropdownMenuItem(text={Text("Compartilhar música")},enabled=title.isNotBlank(),onClick={showMore=false;sharing=true},leadingIcon={Icon(Icons.Default.Share,null)})
                        DropdownMenuItem(text={Text(if(fullControls||track!=null)"Baixar para ouvir offline" else "Ouça offline com Premium")},enabled=title.isNotBlank(),onClick={showMore=false;if(!fullControls&&track==null){premiumOffer();return@DropdownMenuItem};if(offlineTrack!=null&&allowed(offlineTrack)){if(offlineState.saved.any{it==offlineTrack})onOfflineOpen()else onOfflineSave(offlineTrack)}else if(nativeHit!=null){if(offlineState.nativeSaved.any{it.hit.id==nativeHit.id})onOfflineOpen()else onNativeSave(nativeHit)}else downloadInfo=true},leadingIcon={Icon(Icons.Default.Download,null)})
                        DropdownMenuItem(text={Text(if(favorite)"Remover dos favoritos" else "Curtir música")},enabled=canSave,onClick={showMore=false;onFavorite()},leadingIcon={Icon(if(favorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,null,tint=if(favorite)neon else Color.White)})
                        if(nativeHit!=null)DropdownMenuItem(text={Text(if(nativeHit.id in hiddenSongs)"Voltar a recomendar esta música" else "Não recomendar esta música")},enabled=preferenceReady,onClick={
                            showMore=false
                            val hidden=nativeHit.id in hiddenSongs
                            val owner=preferenceUid
                            preferenceScope.launch{
                                val ok=try{toggleScopedHiddenSong(castContext,owner,nativeHit.id)}catch(e:CancellationException){throw e}catch(_:Exception){false}
                                if(NeroSupabase.activeUid.value==owner)android.widget.Toast.makeText(castContext,if(!ok)"Não foi possível atualizar a preferência." else if(hidden)"Música liberada para recomendações." else "Música ocultada das recomendações.",android.widget.Toast.LENGTH_SHORT).show()
                            }
                        })
                        DropdownMenuItem(text={Text(savedPlaylistLabel(savedPlaylists)?:"Adicionar à playlist")},enabled=canSave,onClick={showMore=false;onSave()},leadingIcon={Icon(if(savedPlaylists.isNotEmpty())Icons.Default.CheckCircle else Icons.Default.AddCircleOutline,null,tint=neon)})
                        DropdownMenuItem(text={Text(if(radioBusy)"Preparando rádio…" else "Rádio desta faixa")},enabled=ready&&canRadio&&!radioBusy,onClick={showMore=false;onRadio()})
                        if(NativeMusicCatalog.enabled)DropdownMenuItem(text={Text(if(autoplay)"Autoplay online: ligado" else "Autoplay online: desligado")},onClick={showMore=false;onToggleAutoplay()})
                        DropdownMenuItem(text={Text("NERO Studio · Trocar tema")},enabled=preferenceReady&&preferenceUid!=null,onClick={showMore=false;showStudio=true})
                        if(BuildConfig.FULL_FEATURES)DropdownMenuItem(text={Text("Equalizador")},onClick={showMore=false;onEqualizer()})
                        DropdownMenuItem(text={Column{Text("Tempo e tonalidade");Text(if(fullControls)"Ajustar velocidade e tom da música" else "Exclusivo Premium",style=MaterialTheme.typography.bodySmall)}},enabled=ready&&!videoMode&&mediaId.isNotBlank()&&videoPlayer!=null,onClick={showMore=false;if(NeroPlaybackAccess.allowed())showTempoPitch=true else premiumOffer()},leadingIcon={Icon(if(fullControls)Icons.Default.Tune else Icons.Default.Lock,null,tint=MaterialTheme.colorScheme.primary)})
                        DropdownMenuItem(text={Text("Dispositivos")},onClick={showMore=false;showDevices=true},leadingIcon={Icon(Icons.Default.Devices,null)})
                        DropdownMenuItem(text={Text("Fila de reprodução")},enabled=ready,onClick={showMore=false;onQueue()})
                        DropdownMenuItem(text={Text("Temporizador")},enabled=ready,onClick={showMore=false;showTimer=true})
                    }
                }
            }
            if(canVideo)Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                listOf(false,true).forEach{video->
                    val selected=videoMode==video
                    val shape=RoundedCornerShape(50)
                    val outline=if(selected)neon else aqua.copy(alpha=.7f)
                    Row(Modifier.height(40.dp).widthIn(min=108.dp).clip(shape)
                        .background(if(selected)Brush.horizontalGradient(listOf(neon,aqua))else Brush.horizontalGradient(listOf(panel,Color(palette.background))))
                        .border(1.dp,outline,shape).clickable(enabled=ready&&(!selected||(video&&clipAllowed))){
                            if(video&&clipAllowed){clipDismissed=false;openDedicatedClip(videoMode)}else onVideoToggle()
                        }.padding(horizontal=12.dp),
                        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
                        Icon(if(video)Icons.Default.OndemandVideo else Icons.Default.MusicNote,null,tint=if(selected)Color.Black else neon,modifier=Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp));Text(if(video)"Vídeo" else "Música",color=if(selected)Color.Black else Color.White,fontWeight=FontWeight.Bold,fontSize=14.sp)
                    }
                }
            }
            if(videoMode&&videoPlayer!=null){
                NativeVideoSurface(videoPlayer,Modifier.fillMaxWidth().aspectRatio(16f/9f).clip(RoundedCornerShape(14.dp)))
                NeroVideoRecovery(videoPlayer,mediaId,videoQuality,onVideoToggle)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                    ClipQualityMenu(videoQuality,onVideoQuality,ready)
                    Row(verticalAlignment=Alignment.CenterVertically){
                        if(pipSupported)IconButton(onClick=onPip){Icon(Icons.Default.PictureInPictureAlt,"Janela flutuante")}
                        IconButton(onClick={fullscreen=true}){Icon(Icons.Default.Fullscreen,"Tela cheia")}
                    }
                }
            }
            else {
                val shape=RoundedCornerShape(22.dp)
                Box(Modifier.size(coverSize).shadow(10.dp,shape).background(panel,shape)
                    .border(2.dp,Brush.linearGradient(listOf(neon,aqua,neon)),shape)
                    .clip(shape).padding(2.dp).clip(RoundedCornerShape(20.dp)),contentAlignment=Alignment.Center){
                    if(remoteCover!=null&&track==null)NeroArtwork(model=remoteCover,contentDescription="Capa da faixa",contentScale=ContentScale.Crop,modifier=Modifier.fillMaxSize(),large=true)
                    else LocalArtwork(track,Modifier.fillMaxSize(),large=true)
                }
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(title.ifBlank{"Nenhuma faixa"},fontSize=if(compact)21.sp else 24.sp,lineHeight=if(compact)24.sp else 27.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(displayArtistName(artist),color=Color.LightGray,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    savedPlaylistLabel(savedPlaylists)?.let{Text(it,color=neon,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
                    track?.album?.takeUnless{it=="Álbum desconhecido"}?.let{Text(it,color=Color.LightGray,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
                }
                FilledTonalIconButton(onClick=onSave,enabled=canSave){Icon(if(savedPlaylists.isNotEmpty())Icons.Default.CheckCircle else Icons.Default.AddCircleOutline,savedPlaylistLabel(savedPlaylists)?:"Adicionar à playlist",tint=neon)}
                FilledTonalIconButton(onClick=onFavorite,enabled=canSave){Icon(if(favorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,if(favorite)"Descurtir música" else "Curtir música",tint=if(favorite)neon else Color.White)}
                FilledTonalIconButton(onClick=onLyrics,enabled=ready&&title.isNotBlank()){Icon(Icons.Default.Lyrics,"Letras",tint=aqua)}
            }
            Column(Modifier.fillMaxWidth()){
                if(!videoMode&&studio.showBars)NeroMotionBars(playing,Modifier.fillMaxWidth().height(20.dp),primary=neon,secondary=aqua)
                Slider(modifier=Modifier.fillMaxWidth().height(32.dp),value=seekPreview?:if(duration>0)(position.toFloat()/duration).coerceIn(0f,1f)else 0f,
                    onValueChange={seekPreview=it},onValueChangeFinished={
                        seekPreview?.let{if(duration>0)onSeek((it*duration).toLong())};seekPreview=null
                    },enabled=ready&&duration>0&&fullControls,colors=SliderDefaults.colors(thumbColor=neon,activeTrackColor=neon,inactiveTrackColor=aqua.copy(alpha=.25f),disabledThumbColor=neon,disabledActiveTrackColor=neon,disabledInactiveTrackColor=aqua.copy(alpha=.25f)))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Text(clock(seekPreview?.let{(it*duration).toLong()}?:position),fontSize=12.sp,color=Color.LightGray)
                    Text(clock(duration),fontSize=12.sp,color=Color.LightGray)
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                val skipShape=RoundedCornerShape(22.dp)
                val skipSize=if(narrowControls)48.dp else 54.dp
                val playSize=if(narrowControls)64.dp else 76.dp
                val relativeSeek=ready&&fullControls&&duration>0&&canNeroSeekTenSeconds(videoPlayer,mediaId)
                IconButton(onClick=onPrevious,enabled=ready&&fullControls,
                    modifier=Modifier.size(skipSize).background(panel.copy(alpha=.85f),skipShape).border(1.dp,aqua.copy(alpha=.65f),skipShape)){
                    Icon(Icons.Default.SkipPrevious,"Anterior",tint=if(fullControls)Color.White else Color.White.copy(alpha=.28f),modifier=Modifier.size(32.dp))
                }
                IconButton(onClick={neroSeekTenSeconds(videoPlayer,mediaId,false)},enabled=relativeSeek,modifier=Modifier.size(48.dp)){
                    Icon(Icons.Default.Replay10,"Retroceder 10 segundos",tint=if(relativeSeek)Color.White else Color.White.copy(alpha=.28f),modifier=Modifier.size(28.dp))
                }
                Box(Modifier.size(playSize+8.dp).background(neon.copy(alpha=.12f),RoundedCornerShape(50)).border(1.dp,neon.copy(alpha=.5f),RoundedCornerShape(50)),contentAlignment=Alignment.Center){
                    FilledIconButton(onClick=onPlayPause,enabled=ready,modifier=Modifier.size(playSize)
                        .shadow(10.dp,RoundedCornerShape(50)).border(1.dp,neon,RoundedCornerShape(50)),
                        colors=IconButtonDefaults.filledIconButtonColors(containerColor=neon,contentColor=Color.Black)){
                        Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,"Reproduzir ou pausar",Modifier.size(40.dp))
                    }
                }
                IconButton(onClick={neroSeekTenSeconds(videoPlayer,mediaId,true)},enabled=relativeSeek,modifier=Modifier.size(48.dp)){
                    Icon(Icons.Default.Forward10,"Adiantar 10 segundos",tint=if(relativeSeek)Color.White else Color.White.copy(alpha=.28f),modifier=Modifier.size(28.dp))
                }
                IconButton(onClick=onNext,enabled=ready&&nextAvailable,
                    modifier=Modifier.size(skipSize).background(panel.copy(alpha=.85f),skipShape).border(1.dp,aqua.copy(alpha=.65f),skipShape)){
                    Icon(Icons.Default.SkipNext,"Próxima",tint=if(ready&&nextAvailable)Color.White else Color.White.copy(alpha=.28f),modifier=Modifier.size(32.dp))
                }
            }
            Row(Modifier.fillMaxWidth().background(panel.copy(alpha=.65f),RoundedCornerShape(28.dp))
                .border(1.dp,aqua.copy(alpha=.3f),RoundedCornerShape(28.dp)),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick={showDevices=true},modifier=Modifier.weight(1f)){Icon(Icons.Default.Devices,"Dispositivos de áudio",tint=aqua)}
                IconButton(onClick=onQueue,enabled=ready,modifier=Modifier.weight(1f)){Icon(Icons.Default.QueueMusic,"Fila",tint=aqua)}
                IconButton(onClick={showTimer=true},enabled=ready,modifier=Modifier.weight(1f)){Icon(Icons.Default.Timer,"Temporizador de sono",tint=if(deadline!=null)neon else Color.White)}
                IconButton(onClick=onShuffle,enabled=ready&&fullControls,modifier=Modifier.weight(1f)){Icon(Icons.Default.Shuffle,"Aleatório",tint=if(shuffle||!fullControls)neon else Color.White)}
                IconButton(onClick=onRepeat,enabled=ready&&fullControls,modifier=Modifier.weight(1f)){Icon(if(repeat==Player.REPEAT_MODE_ONE)Icons.Default.RepeatOne else Icons.Default.Repeat,"Repetição",tint=if(!fullControls)Color.White.copy(alpha=.32f) else if(repeat!=Player.REPEAT_MODE_OFF)neon else Color.White)}
                if(BuildConfig.FULL_FEATURES)IconButton(onClick=onEqualizer,modifier=Modifier.weight(1f)){Icon(Icons.Default.Equalizer,"Equalizador",tint=aqua)}
            }
            if(BuildConfig.NERO_TV_EXPERIMENT&&tvVolumeState.target!=null&&tvVolumeState.value!=null){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                    OutlinedButton(onClick={NeroWvcVolume.adjust(castContext,-5)},enabled=!tvVolumeState.busy){Text("−")}
                    Text("Volume TV: "+tvVolumeState.value+"%",fontSize=13.sp,color=Color.White)
                    OutlinedButton(onClick={NeroWvcVolume.adjust(castContext,5)},enabled=!tvVolumeState.busy){Text("+")}
                }
                TextButton(onClick={NeroWvcVolume.clear()}){Text("Voltar ao volume do telefone")}
            }
            if(BuildConfig.NERO_TV_EXPERIMENT)tvVolumeState.notice?.let{Text(it,color=Color.LightGray,fontSize=12.sp)}
            if(nativeHit!=null){
                val saved=offlineState.nativeSaved.any{it.hit.id==nativeHit.id}
                val active=offlineState.nativeActive?.id==nativeHit.id
                OutlinedButton(enabled=saved||(offlineState.active==null&&offlineState.nativeActive==null&&offlineState.batchTotal==0),onClick={if(saved)onOfflineOpen()else if(!fullControls)premiumOffer()else onNativeSave(nativeHit)},modifier=Modifier.fillMaxWidth()){
                    Icon(if(saved)Icons.Default.CheckCircle else if(!fullControls)Icons.Default.Lock else Icons.Default.Download,null,tint=if(saved)neon else aqua)
                    Spacer(Modifier.width(8.dp))
                    Text(if(saved)"Baixada · ouvir offline" else if(active)"Baixando "+(offlineState.progress*100).toInt()+"%" else if(!fullControls)"Ouça offline com Premium" else "Baixar música")
                }
                if(active)LinearProgressIndicator(progress={offlineState.progress},modifier=Modifier.fillMaxWidth())
                offlineState.notice?.let{Text(it,fontSize=12.sp,color=Color.LightGray)}
            }else OfflinePlayerButton(offlineTrack,track!=null,offlineState,onSave=onOfflineSave,onOpen=onOfflineOpen,onInfo={downloadInfo=true},enabled=title.isNotBlank())
            OutlinedButton(enabled=title.isNotBlank(),onClick={sharing=true},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.Share,null);Spacer(Modifier.width(8.dp));Text("Compartilhar música")}
            if(deadline!=null)Text("Pausar em "+clock(remaining),color=neon,fontSize=12.sp)
            if(canRadio)OutlinedButton(onClick=onRadio,enabled=ready&&!radioBusy){Icon(Icons.Default.Radio,null);Spacer(Modifier.width(8.dp));Text("Rádio desta faixa")}
            error?.let{
                Text(if(videoMode)"Vídeo indisponível. Tente novamente ou volte à música." else "Não foi possível tocar esta música. Tente novamente.",color=MaterialTheme.colorScheme.error)
                OutlinedButton(enabled=ready,onClick=onRetry,modifier=Modifier.fillMaxWidth()){Text("Tentar novamente")}
                if(videoMode)OutlinedButton(onClick=onVideoToggle){Text("Voltar para música")}
            }
            if(mediaId.isNotBlank()){
                PlayerLyricsPreview(mediaId,title,artist,position,duration,track?.uri,onLyrics)
                PlayerContextShelf(shareRef,artist,origin,ready,onOpenAlbum,onExploreArtist,onRelatedQueue)
            }
        }
    }
    }
}
