package br.com.timachado.neromusic

import android.Manifest
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.util.Rational
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

private val Blue:Color @Composable get()=MaterialTheme.colorScheme.tertiary
private val Cyan:Color @Composable get()=MaterialTheme.colorScheme.secondary
private val Green:Color @Composable get()=MaterialTheme.colorScheme.primary
private val SurfaceDark:Color @Composable get()=MaterialTheme.colorScheme.surface

class MainActivity : ComponentActivity() {
    override fun onKeyDown(keyCode:Int,event:android.view.KeyEvent):Boolean{
        if(BuildConfig.NERO_TV_EXPERIMENT&&NeroWvcVolume.key(this,event))return true
        return super.onKeyDown(keyCode,event)
    }
    override fun onKeyUp(keyCode:Int,event:android.view.KeyEvent):Boolean{
        if(BuildConfig.NERO_TV_EXPERIMENT&&NeroWvcVolume.key(this,event))return true
        return super.onKeyUp(keyCode,event)
    }

    private var pipMode by mutableStateOf(false)
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(isInPictureInPictureMode,newConfig)
        pipMode=isInPictureInPictureMode
    }
    private fun enterClipPip():Boolean{
        if(!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))return false
        return runCatching{enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16,9)).build())}.getOrDefault(false)
    }
    private var incomingShare by mutableStateOf<String?>(null)
    private var incomingExternal by mutableStateOf<String?>(null)
    private var shareRevision by mutableIntStateOf(0)
    private fun acceptShare(intent:Intent?){
        if(intent==null)return
        when(intent.action){
            Intent.ACTION_VIEW->{
                val link=intent.dataString?:return
                if(ShareLinks.parse(link)!=null){incomingExternal=null;incomingShare=link;shareRevision++}
            }
            Intent.ACTION_SEND->{
                if(intent.type !in setOf("text/plain","text/uri-list"))return
                val text=runCatching{intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(4096)}.getOrNull().orEmpty()
                val subject=runCatching{intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.take(512)}.getOrNull().orEmpty()
                val payload=listOf(subject,text).filter{it.isNotBlank()}.distinct().joinToString("\n").take(4096)
                if(payload.isBlank()){
                    android.widget.Toast.makeText(this,"Compartilhe um título ou link de música.",android.widget.Toast.LENGTH_SHORT).show()
                    return
                }
                val share=parseNeroIncomingShare(payload,ShareLinks::parse)
                incomingShare=share.neroLink
                incomingExternal=if(share.neroLink==null)payload else null
                shareRevision++
            }
        }
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);acceptShare(intent)}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pipMode=isInPictureInPictureMode
        if(savedInstanceState==null)acceptShare(intent) else {
            incomingShare=savedInstanceState.getString("nero_pending_share")
            incomingExternal=savedInstanceState.getString("nero_pending_external")
        }
        setContent {
            val appearance=rememberNeroPlayerTheme()
            val studio=rememberNeroStudioSettings(appearance)
            CompositionLocalProvider(LocalNeroTheme provides studio.globalTheme,LocalNeroStudioSettings provides studio){
                MaterialTheme(colorScheme=studio.palette(studio.globalTheme).scheme()){ NeroApp(incomingShare,shareRevision,onShareClosed={incomingShare=null},incomingExternal=incomingExternal,onExternalClosed={incomingExternal=null},pipMode=pipMode,pipSupported=packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE),onPip={enterClipPip()}) }
            }
        }
    }
    override fun onSaveInstanceState(outState:Bundle){super.onSaveInstanceState(outState);outState.putString("nero_pending_share",incomingShare);outState.putString("nero_pending_external",incomingExternal)}
}
private fun timestamp(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun NeroApp(incomingShare:String?,shareRevision:Int,onShareClosed:()->Unit,incomingExternal:String?,onExternalClosed:()->Unit,pipMode:Boolean,pipSupported:Boolean,onPip:()->Boolean) {
    val context = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var scan by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(granted, scan) {
        if (granted) {
            loading = true
            error = null
            try { tracks = withContext(Dispatchers.IO) { loadTracks(context) } }
            catch (e: SecurityException) { granted = false; error = "Acesso às músicas não autorizado." }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = "Não foi possível carregar a biblioteca." }
            finally { loading = false }
        } else tracks = emptyList()
    }
    val prefs = remember { context.getSharedPreferences("nero_library", 0) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()) }
    fun toggle(id: String) {
        val current=prefs.getStringSet("favorites",emptySet()).orEmpty().toSet()
        favorites = if (id in current) current - id else current + id
        prefs.edit().putStringSet("favorites", favorites).apply()
    }
    val radioScope=rememberCoroutineScope()
    var radioBusy by remember{mutableStateOf(false)}
    var autoplay by remember{mutableStateOf(NeroAutoplay.enabled(context))}
    val accountUid by NeroSupabase.activeUid.collectAsState()
    val accountReady by NeroSupabase.identityReady.collectAsState()
    val accountChanges by NeroAccountSync.changes.collectAsState()
    val accountEdits by NeroAccountSync.edits.collectAsState()
    fun scopedFavorites(uid:String?):List<OnlineRef> =
        if(uid==null)readOnlineFavorites(context)
        else NeroAccountLibraryStore.read(context,uid)?.pending?.favorites.orEmpty()
    var onlineFavorites by remember(accountUid,accountReady) {
        mutableStateOf(runCatching{if(accountReady)scopedFavorites(accountUid)else emptyList()})
    }
    LaunchedEffect(accountUid,accountReady,accountChanges){
        if(accountReady)onlineFavorites=runCatching{scopedFavorites(accountUid)}
    }
    DisposableEffect(prefs,accountUid,accountReady){
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
            if(key=="favorites")favorites=prefs.getStringSet("favorites",emptySet()).orEmpty().toSet()
            if(key=="online_favorite_revision"&&accountReady&&accountUid==null)onlineFavorites=runCatching{readOnlineFavorites(context)}
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    fun toggleOnline(ref:OnlineRef){
        if(!accountReady||NeroSupabase.activeUid.value!=accountUid)return
        val uid=accountUid
        if(uid!=null){
            radioScope.launch{
                try{NeroAccountSync.toggleFavorite(context,uid,ref)}
                catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){android.widget.Toast.makeText(context,"Não foi possível salvar este favorito na conta.",android.widget.Toast.LENGTH_SHORT).show()}
            }
        }else try{val current=readOnlineFavorites(context);val next=if(current.any{it.id==ref.id})current.filterNot{it.id==ref.id}else listOf(ref)+current
            saveOnlineFavorites(context,next);onlineFavorites=Result.success(next)
        }catch(_:Exception){android.widget.Toast.makeText(context,"Não foi possível atualizar favoritos.",android.widget.Toast.LENGTH_SHORT).show()}
    }
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var connectionError by remember { mutableStateOf(false) }
    var connectionEpoch by remember { mutableIntStateOf(0) }
    var retries by remember { mutableIntStateOf(0) }
    val lifecycle=(context as? androidx.lifecycle.LifecycleOwner)?.lifecycle
    var foreground by remember(lifecycle){mutableStateOf(lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)?:true)}
    DisposableEffect(lifecycle){
        val observer=androidx.lifecycle.LifecycleEventObserver{source,_->
            foreground=source.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        }
        lifecycle?.addObserver(observer)
        onDispose{lifecycle?.removeObserver(observer)}
    }
    val welcomeShowing=NeroWelcomeFlow(accountUid,accountReady,foreground,pipMode)
    NeroUpdateNotice(showDialog=!welcomeShowing)
    val presenceRevision by NeroPresence.revision.collectAsState()
    LaunchedEffect(foreground,accountUid,accountReady,presenceRevision){
        val uid=accountUid ?: return@LaunchedEffect
        if(!foreground||!accountReady)return@LaunchedEffect
        while(true){
            val ok=NeroPresence.sync(context.applicationContext,uid)
            delay(if(ok) 6*60*60*1000L else 15*60*1000L)
        }
    }
    LaunchedEffect(foreground,accountUid,accountEdits){
        if(!foreground)return@LaunchedEffect
        if(!NeroSupabase.configured){NeroSupabase.markGuestReady();return@LaunchedEffect}
        if(accountUid!=null)delay(650)
        try{
            val signed=NeroSupabase.session(context,false)
            if(accountUid==signed.uid)NeroAccountSync.pull(context,signed.uid)
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){}
    }
    DisposableEffect(context,connectionEpoch) {
        var active = true
        connectionError=false
        val listener=object:MediaController.Listener{
            override fun onDisconnected(disconnected:MediaController){
                if(active){
                    controller=null
                    connectionError=true
                }
            }
        }
        val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java)))
            .setListener(listener).buildAsync()
        future.addListener({
            if(active)try{
                val connected=future.get()
                if(connected.isConnected){controller=connected;connectionError=false;retries=0}
                else{controller=null;connectionError=true}
            }catch(_:Exception){controller=null;connectionError=true}
        }, ContextCompat.getMainExecutor(context))
        onDispose { active = false; MediaController.releaseFuture(future) }
    }
    LaunchedEffect(connectionError,foreground,connectionEpoch){
        if(connectionError&&foreground&&retries<3){
            delay(400L*(retries+1))
            retries++
            connectionEpoch++
        }
    }
    var nowId by remember { mutableStateOf("") }
    var miniPlayerDismissed by remember { mutableStateOf(false) }
    var videoMode by remember{mutableStateOf(false)}
    var videoQuality by remember{mutableIntStateOf(0)}
    var nowOrigin by remember{mutableStateOf<PlaybackOrigin?>(null)}
    var nowOpenRef by remember { mutableStateOf<OnlineRef?>(null) }
    var addLocal by remember { mutableStateOf<Track?>(null) }
    var addOnline by remember { mutableStateOf<OnlineRef?>(null) }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var playingAudioAd by remember { mutableStateOf(false) }
    var playRequested by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var shuffle by remember { mutableStateOf(false) }
    var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var playbackErrorCode by remember { mutableStateOf<Int?>(null) }
    var playbackErrorIndex by remember { mutableIntStateOf(-1) }
    val audioReport by NeroAudioReport.current.collectAsState()
    val playbackError=playbackErrorCode?.let{code->
        audioReport?.takeIf{it.id==nowId&&it.index==playbackErrorIndex&&it.code==code&&!videoMode}?.message
            ?:neroAudioReason(code,null,false,false)
    }
    var nextAvailable by remember(controller) { mutableStateOf(false) }
    // Metadata is event-driven. Only the visible progress indicator needs polling.
    DisposableEffect(controller,foreground) {
        val p=controller
        if(p==null){
            miniPlayerDismissed=false;nowId="";nowOpenRef=null;nowOrigin=null;title="";artist="";playing=false;playingAudioAd=false;playRequested=false;buffering=false;pos=0L;duration=0L;videoMode=false;playbackErrorCode=null;playbackErrorIndex=-1
            onDispose{}
        }else if(!foreground||!p.isConnected){
            onDispose{}
        }else{
            fun refresh(){
                if(!p.isConnected)return
                val currentItem=p.currentMediaItem
                val nextId=currentItem?.mediaId.orEmpty()
                if(nextId!=nowId||p.isPlaying||neroPlayRequested(p.playWhenReady,p.playbackState))miniPlayerDismissed=false
                nowId = nextId
                nowOrigin=currentItem?.playbackOrigin()
                videoMode=currentItem?.isNeroVideo()==true
                videoQuality=currentItem?.videoQuality()?:0
                nowOpenRef = currentItem?.let{openRefFromItem(it)?:youtubeRefFromItem(it)}
                title = p.mediaMetadata.title?.toString().orEmpty().ifBlank{currentItem?.mediaMetadata?.title?.toString().orEmpty()}
                artist = currentItem?.mediaMetadata?.extras?.getString("nero_artist_original")?:p.mediaMetadata.artist?.toString().orEmpty().ifBlank{currentItem?.mediaMetadata?.artist?.toString().orEmpty()}
                playing = p.isPlaying
                playingAudioAd=p.isPlayingAd
                playRequested = neroPlayRequested(p.playWhenReady,p.playbackState)
                buffering = p.playbackState==Player.STATE_BUFFERING
                pos = p.currentPosition.coerceAtLeast(0)
                duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
                nextAvailable = !playingAudioAd&&p.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)&&p.hasNextMediaItem()
                shuffle = p.shuffleModeEnabled
                repeat = p.repeatMode
                playbackErrorIndex=p.currentMediaItemIndex
                playbackErrorCode=p.playerError?.errorCode
            }
            val listener=object:Player.Listener{
                override fun onEvents(player:Player,events:Player.Events){refresh()}
            }
            p.addListener(listener)
            refresh()
            onDispose{p.removeListener(listener)}
        }
    }
    LaunchedEffect(controller,foreground,playing){
        val p=controller?:return@LaunchedEffect
        if(!foreground||!playing)return@LaunchedEffect
        while(p.isConnected&&p.isPlaying){
            pos=p.currentPosition.coerceAtLeast(0L)
            delay(350L)
        }
    }
    var tab by remember { mutableIntStateOf(3) }
    var premiumReturnTab by remember { mutableIntStateOf(3) }
    var searchSeed by remember { mutableStateOf("") }
    var searchAutoFocus by remember { mutableStateOf(false) }
    var searchOpenAudio by remember { mutableStateOf(false) }
    var externalSearchRevision by remember { mutableIntStateOf(0) }

    var libraryPage by remember { mutableIntStateOf(8) }
    var librarySelection by remember { mutableStateOf<String?>(null) }
    var libraryCreate by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val offlineManager=remember(context){OfflineManager(context.applicationContext)}
    val offlineState by offlineManager.state.collectAsState()
    LaunchedEffect(Unit){NeroTrackDurations.initialize(context);offlineManager.reload()}
    LaunchedEffect(nowId,duration){if(duration>0)NeroTrackDurations.record(nowId,duration/1000L)}
    var fullPlayer by rememberSaveable { mutableStateOf(false) }
    var embeddedVideo by remember { mutableStateOf<YouTubeHit?>(null) }
    var embeddedOwner by remember { mutableStateOf<String?>(null) }
    var embeddedSession by remember { mutableStateOf<NeroEmbeddedVideoSession?>(null) }
    var resumeAudioFor by remember { mutableStateOf<Pair<String,Long>?>(null) }
    fun closeEmbeddedVideo(resume:Boolean){
        val expected=embeddedOwner
        val session=embeddedSession
        if(resume&&embeddedVideo!=null&&expected!=null){
            resumeAudioFor=expected to (session?.positionMs?:pos)
        }else resumeAudioFor=null
        embeddedVideo=null;embeddedSession=null;embeddedOwner=null
    }
    LaunchedEffect(fullPlayer,foreground,nowId,embeddedVideo){
        if(embeddedVideo!=null&&(!fullPlayer||!foreground||nowId!=embeddedOwner))closeEmbeddedVideo(false)
    }
    LaunchedEffect(embeddedVideo,resumeAudioFor,foreground){
        val request=resumeAudioFor
        if(embeddedVideo==null&&request!=null){
            // Allow the WebView to be released and its audio focus to return.
            delay(180L)
            if(foreground)controller?.let{p->
                if(p.isConnected&&p.currentMediaItem?.mediaId==request.first&&!p.isPlayingAd&&p.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)){
                    if(NeroPlaybackAccess.allowed()&&p.isCurrentMediaItemSeekable&&p.duration>0&&p.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)){
                        p.seekTo(request.second.coerceIn(0L,(p.duration-1000L).coerceAtLeast(0L)))
                    }
                    if(p.playbackState==Player.STATE_IDLE&&p.isCommandAvailable(Player.COMMAND_PREPARE))p.prepare()
                    p.play()
                }
            }
            resumeAudioFor=null
        }
    }
    DisposableEffect(controller,embeddedVideo){
        val p=controller
        val listener=object:Player.Listener{
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){if(playWhenReady&&embeddedVideo!=null)closeEmbeddedVideo(false)}
        }
        if(embeddedVideo!=null)p?.addListener(listener)
        onDispose{p?.removeListener(listener)}
    }
    LaunchedEffect(fullPlayer){if(fullPlayer)miniPlayerDismissed=false}
    var showAccount by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var playerArtist by remember{mutableStateOf<String?>(null)}
    var playerAlbum by remember{mutableStateOf<NativeCollection?>(null)}
    BackHandler(embeddedVideo!=null || fullPlayer || showAccount || showEq || showLyrics || showQueue || tab==5) { if(embeddedVideo!=null) closeEmbeddedVideo(true) else if(showQueue) showQueue = false else if(showLyrics) showLyrics = false else if(showEq) showEq = false else if(showAccount) showAccount = false else if(fullPlayer) fullPlayer = false else if(tab==5) tab=premiumReturnTab }
    val filtered = remember(tracks, tab, query, favorites) {
        tracks.filter { t -> (tab != 2 || t.id.toString() in favorites) &&
            (tab != 1 || t.title.contains(query, true) || t.artist.contains(query, true) || t.album.contains(query,true) || t.genre.contains(query,true)) }
    }
    fun play(t: Track) {
        val p = controller ?: return
        val queue = filtered.ifEmpty { listOf(t) }
        p.setMediaItems(queue.map { it.mediaItem() }, queue.indexOf(t).coerceAtLeast(0), 0L)
        p.prepare(); p.play()
    }
    fun startRadio(queue:List<Track>) {
        val p=controller ?: return
        if(queue.isEmpty())return
        p.shuffleModeEnabled=false
        p.repeatMode=Player.REPEAT_MODE_OFF
        p.setMediaItems(queue.map{it.mediaItem()},0,0L)
        p.prepare();p.play()
    }
    if(pipMode){
        Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment=Alignment.Center){
            val p=controller
            if(p!=null&&videoMode)NativeVideoSurface(p,Modifier.fillMaxSize())
            else if(nowOpenRef?.coverUrl!=null)NeroArtwork(model=nowOpenRef?.coverUrl,contentDescription=null,modifier=Modifier.fillMaxHeight().aspectRatio(1f))
            else Icon(Icons.Default.MusicNote,null,tint=Cyan)
        }
        return
    }
    addLocal?.let { SaveLocalTrackDialog(it,onClose={addLocal=null}) }
    addOnline?.let { key(accountUid,accountReady){SaveOnlineDialog(listOf(it),onClose={addOnline=null})} }
    incomingExternal?.let{payload->
        key(shareRevision,payload){
            NeroReceiveExternalDialog(payload,onClose=onExternalClosed,onSearch={term->
                fullPlayer=false;showAccount=false;showEq=false;showLyrics=false;showQueue=false
                playerArtist=null;playerAlbum=null;addLocal=null;addOnline=null
                searchSeed=term;searchOpenAudio=false;searchAutoFocus=false;externalSearchRevision++;tab=1
                onExternalClosed()
            })
        }
    }
    incomingShare?.let{link->
        key(shareRevision,link,accountUid,accountReady){
            ReceiveShareDialog(initialLink=link,onClose=onShareClosed,onImport={incoming->
                val owner=accountUid
                radioScope.launch{
                    try{
                        val current=scopedOnlineLists(context,owner)
                        val next=current+OnlineList(java.util.UUID.randomUUID().toString(),incoming.name,sharedPlaylistRefs(incoming))
                        saveScopedOnlineLists(context,owner,current,next)
                        if(NeroSupabase.activeUid.value==owner){
                            fullPlayer=false;showAccount=false;showEq=false;showLyrics=false;showQueue=false
                            tab=0;libraryPage=7;librarySelection=next.last().id;onShareClosed()
                        }
                    }catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(_:Exception){android.widget.Toast.makeText(context,"Não foi possível importar para esta biblioteca.",android.widget.Toast.LENGTH_SHORT).show()}
                }
            },onPlay=if(controller!=null){incoming:SharedPlaylist->
                val queue=sharedPlaylistRefs(incoming).mapNotNull{if(NativeMusicCatalog.enabled)musicHitFromRef(it)?.queueItem()else null}
                if(queue.isNotEmpty()){controller?.let{player->player.shuffleModeEnabled=false;player.repeatMode=Player.REPEAT_MODE_OFF;player.setMediaItems(queue,0,0L);player.prepare();player.play()};fullPlayer=true}
                else{val first=incoming.songs.first();searchSeed=first.title+" "+first.artist;searchAutoFocus=false;tab=1;fullPlayer=false}
                showAccount=false;showEq=false;showLyrics=false;showQueue=false
                onShareClosed()
            }else null)
        }
    }
    val savedIndex=rememberNeroSavedIndex()
    val currentLocal=tracks.firstOrNull{it.id.toString()==nowId}
    val savedDestinations=savedIndex.destinations(nowOpenRef,currentLocal?.id)
    val promoSurface=foreground&&!welcomeShowing&&!showAccount&&!fullPlayer&&!showEq&&!showLyrics&&!showQueue&&
        playerAlbum==null&&playerArtist==null&&incomingShare==null&&incomingExternal==null&&
        addLocal==null&&addOnline==null&&tab in setOf(0,1,2,3,4)
    val showFreeAds=rememberNeroFreeAds(accountUid,accountReady,promoSurface)
    val showExternalAds=rememberNeroExternalAds(showFreeAds,!playing&&!playRequested&&!buffering)
    val adCadence=remember{NeroFreeAdCadence()}
    var showFreeOffer by remember(accountUid,accountReady){mutableStateOf(false)}
    val tryInterstitial=rememberNeroInterstitial(showExternalAds&&!showFreeOffer)
    LaunchedEffect(showFreeAds){if(!showFreeAds)showFreeOffer=false}
    fun maybeShowFreeOffer(destination:Int){
        if(!playingAudioAd&&adCadence.navigation(showFreeAds,!showAccount&&tab!=destination,android.os.SystemClock.elapsedRealtime())){
            val playbackIdle=controller?.let{p->p.isConnected&&!p.isPlaying&&!p.playWhenReady&&p.playbackState!=Player.STATE_BUFFERING}==true
            val canUseInterstitial=neroInterstitialAllowed(showExternalAds&&!NeroPlaybackAccess.premium.value,playbackIdle,
                promoSurface&&!showFreeOffer,destination)
            if(!canUseInterstitial||!tryInterstitial())showFreeOffer=true
        }
    }
    val openPremiumOffer:()->Unit={playerAlbum=null;playerArtist=null;fullPlayer=false;showAccount=false;showEq=false;showLyrics=false;showQueue=false;if(tab!=5){premiumReturnTab=tab;tab=5}}
    if(showFreeOffer&&showFreeAds){
        NeroFreePromotionDialog(onContinue={showFreeOffer=false},onPremium={showFreeOffer=false;openPremiumOffer()})
    }
    val miniCanDismiss=nowId.isNotEmpty()&&!playing&&!playRequested&&!buffering&&controller?.let{!TogetherFollowerPlayback.owns(it)}==true
    val dismissMiniPlayer:()->Boolean={
        val p=controller
        if(p!=null&&p.isConnected&&p.currentMediaItem?.mediaId==nowId&&!p.isPlaying&&
            !neroPlayRequested(p.playWhenReady,p.playbackState)&&p.playbackState!=Player.STATE_BUFFERING&&
            !TogetherFollowerPlayback.owns(p)){
            miniPlayerDismissed=true;true
        }else false
    }
    val openMiniPlayer:()->Unit={showAccount=false;fullPlayer=true}
    CompositionLocalProvider(LocalNeroPremiumOffer provides openPremiumOffer,LocalNeroSavedIndex provides savedIndex,LocalNeroNowPlaying provides NeroNowPlaying(nowId,playing,buffering,playbackError!=null,retry={expected->controller?.let{p->if(p.currentMediaItem?.mediaId==expected)retryNeroPlayback(p)}},open={playerAlbum=null;playerArtist=null;fullPlayer=true})) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize().safeDrawingPadding(), topBar = {
        if(embeddedVideo!=null) Unit
        else if(playingAudioAd)Text(if(videoMode)"Publicidade · NERO Music — vídeo promocional" else "Publicidade · NERO Music — sua música volta automaticamente",
            modifier=Modifier.fillMaxWidth().background(SurfaceDark).padding(12.dp),color=Green,fontWeight=FontWeight.Bold,fontSize=13.sp)
        else if(showExternalAds&&!showFreeOffer)NeroAdMobBanner()
    }, bottomBar = {
        if (playerAlbum==null && playerArtist==null && !fullPlayer && !showEq && !showLyrics && !showQueue) Column {
            if(showFreeAds)NeroFreePromotionBanner(onPremium=openPremiumOffer)
            NeroAnimatedMiniPlayer(mediaId=nowId,visible=nowId.isNotEmpty()&&!miniPlayerDismissed,canDismiss=miniCanDismiss,onDismiss=dismissMiniPlayer,onOpen=openMiniPlayer){
            Row(Modifier.fillMaxWidth().background(SurfaceDark).clickable(onClick=openMiniPlayer).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val cover=nowOpenRef?.coverUrl
                if(cover!=null)NeroArtwork(model=cover,contentDescription="Capa atual",modifier=Modifier.size(48.dp),contentScale=androidx.compose.ui.layout.ContentScale.Crop)
                else LocalArtwork(tracks.firstOrNull{it.id.toString()==nowId},Modifier.size(48.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(if(playingAudioAd)"Publicidade · NERO Music" else title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    Text(if(playingAudioAd)"A seguir: "+title else displayArtistName(artist), color = Color.LightGray, fontSize = 12.sp, maxLines = 1)
                }
                if(currentLocal!=null||nowOpenRef!=null)IconButton(onClick={if(currentLocal!=null)addLocal=currentLocal else addOnline=nowOpenRef}){
                    Icon(if(savedDestinations.isNotEmpty())Icons.Default.CheckCircle else Icons.Default.AddCircleOutline,contentDescription=savedPlaylistLabel(savedDestinations)?:"Adicionar à playlist",tint=if(savedDestinations.isNotEmpty())Green else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { controller?.let(::toggleNeroPlayback) }) { Icon(if(playbackError!=null)Icons.Default.Refresh else if (playRequested) Icons.Default.Pause else Icons.Default.PlayArrow, if(playbackError!=null)"Tentar novamente" else if(playRequested)"Pausar" else "Reproduzir", tint = Green) }
                IconButton(enabled=nextAvailable,onClick = { controller?.let{neroQueueStep(it,true)} }) { Icon(Icons.Default.SkipNext, "Próxima") }
            }
            }
            NavigationBar(containerColor = MaterialTheme.colorScheme.background) {
                NavigationBarItem(colors = NavigationBarItemDefaults.colors(selectedIconColor = Green, selectedTextColor = Green, indicatorColor = MaterialTheme.colorScheme.primaryContainer, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant), selected = !showAccount&&tab == 3, onClick = { maybeShowFreeOffer(3);showAccount=false;tab = 3 }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("Início") })
                NavigationBarItem(colors = NavigationBarItemDefaults.colors(selectedIconColor = Green, selectedTextColor = Green, indicatorColor = MaterialTheme.colorScheme.primaryContainer, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant), selected = !showAccount&&tab == 1, onClick = { maybeShowFreeOffer(1);showAccount=false;if(tab!=1){searchSeed="";searchAutoFocus=true};tab = 1 }, icon = { Icon(Icons.Default.Search, null) }, label = { Text("Buscar") })
                NavigationBarItem(colors = NavigationBarItemDefaults.colors(selectedIconColor = Green, selectedTextColor = Green, indicatorColor = MaterialTheme.colorScheme.primaryContainer, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant), selected = !showAccount&&tab in setOf(0,2,4), onClick = { maybeShowFreeOffer(0);showAccount=false;tab = 0;libraryPage=8;librarySelection=null }, icon = { Icon(Icons.Default.LibraryMusic, null) }, label = { Text("Biblioteca",maxLines=1,softWrap=false,fontSize=11.sp) })
                NavigationBarItem(colors = NavigationBarItemDefaults.colors(selectedIconColor=Green,selectedTextColor=Green,indicatorColor=MaterialTheme.colorScheme.primaryContainer,unselectedIconColor=MaterialTheme.colorScheme.secondary,unselectedTextColor=MaterialTheme.colorScheme.secondary),selected=!showAccount&&tab==5,onClick={showAccount=false;if(tab!=5){premiumReturnTab=tab;tab=5}},icon={Icon(Icons.Default.WorkspacePremium,null)},label={Text("Premium\nNERO Music",maxLines=2,softWrap=false,fontSize=9.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)})
                NavigationBarItem(colors = NavigationBarItemDefaults.colors(selectedIconColor=Green,selectedTextColor=Green,indicatorColor=MaterialTheme.colorScheme.primaryContainer,unselectedIconColor=MaterialTheme.colorScheme.onSurfaceVariant,unselectedTextColor=MaterialTheme.colorScheme.onSurfaceVariant),selected=showAccount,onClick={showAccount=true},icon={Icon(Icons.Default.AccountCircle,null)},label={Text("Conta")})
            }
        }
    }) { padding ->
        if(playerAlbum!=null){
            val album=playerAlbum!!
            BackHandler{playerAlbum=null}
            key(album.url){NativeAlbumScreen(album,controller!=null,onBack={playerAlbum=null},onQueue={queue,index->controller?.let{p->if(queue.isNotEmpty()){p.shuffleModeEnabled=false;p.repeatMode=Player.REPEAT_MODE_OFF;p.setMediaItems(queue,index,0L);p.prepare();p.play()}};playerAlbum=null;fullPlayer=true})}
        } else if(playerArtist!=null){
            val name=playerArtist!!
            BackHandler{playerArtist=null}
            key(name){NativeArtistScreen(name,emptyList(),controller!=null,onBack={playerArtist=null},onQueue={queue,index->controller?.let{p->if(queue.isNotEmpty()){p.shuffleModeEnabled=false;p.repeatMode=Player.REPEAT_MODE_OFF;p.setMediaItems(queue,index,0L);p.prepare();p.play()}};playerArtist=null;fullPlayer=true},onExplore={term->playerArtist=null;fullPlayer=false;searchSeed=term;searchAutoFocus=false;tab=1},onAlbum={playerAlbum=it})}
        } else if (showQueue) {
            QueueScreen(controller = controller, tracks = tracks, onBack = { showQueue = false;fullPlayer=true }, modifier = Modifier.padding(padding),sourceTitle=nowOrigin?.name?.takeIf{it.isNotBlank()},onHome={showQueue=false;fullPlayer=false;tab=3})
        } else if (showLyrics) {
            LyricsScreen(mediaId = nowId, title = title, artist = artist, position = pos, duration = duration, playing = playRequested,
                localUri = tracks.firstOrNull { it.id.toString() == nowId }?.uri,
                onTogglePlay = { controller?.let(::toggleNeroPlayback) },
                onSeek = { if(NeroPlaybackAccess.allowed())controller?.seekTo(it) }, onBack = { showLyrics = false }, modifier = Modifier.padding(padding))
        } else if (showEq && BuildConfig.FULL_FEATURES) {
            EqualizerScreen(onBack = { showEq = false }, modifier = Modifier.padding(padding))
        } else if (showAccount) {
            NeroSupabaseAccount(onBack={showAccount=false},modifier=Modifier.padding(padding),
                favoriteCount=favorites.size+onlineFavorites.getOrDefault(emptyList()).size,
                autoplay=autoplay,onAutoplay={autoplay=!autoplay;NeroAutoplay.set(context,autoplay)},
                onLibrary={showAccount=false;tab=0;libraryPage=8;librarySelection=null},
                onDownloads={showAccount=false;tab=4},
                onHistory={showAccount=false;tab=0;libraryPage=2;librarySelection=null},
                wifiOnly=offlineState.wifiOnly,onWifiChange=offlineManager::setWifiOnly,
                economicalDownload=offlineState.economical,onDownloadQuality=offlineManager::setEconomical)
        } else if (tab==5 && !fullPlayer) {
            PlansScreen(onBack={tab=premiumReturnTab},modifier=Modifier.padding(padding),canPlayTogether=controller!=null,livePlayer=controller,onTogetherQueue={queue,index->
                controller?.let{p->if(queue.isNotEmpty()){
                    p.shuffleModeEnabled=false;p.repeatMode=Player.REPEAT_MODE_OFF;p.setMediaItems(queue,index,0L);p.prepare();p.play();fullPlayer=true
                }}
            })
        } else if (fullPlayer) {
            val currentTrack=tracks.firstOrNull{it.id.toString()==nowId}
            ImmersivePlayer(
                track=currentTrack,remoteCover=nowOpenRef?.coverUrl,shareRef=nowOpenRef,title=title,artist=artist,position=pos,duration=duration,playing=playRequested,mediaId=nowId,origin=nowOrigin,
                offlineTrack=nowOpenRef?.openAudio,offlineState=offlineState,onNativeSave={hit->if(!NeroPlaybackAccess.allowed())openPremiumOffer()else if(!nativeOfflineAuthorized(hit))android.widget.Toast.makeText(context,"Esta música está disponível para ouvir online.",android.widget.Toast.LENGTH_SHORT).show()else radioScope.launch{offlineManager.saveNative(hit)}},onOfflineSave={t->if(!NeroPlaybackAccess.allowed())openPremiumOffer()else radioScope.launch{offlineManager.save(t)}},onOfflineOpen={fullPlayer=false;tab=4},
                videoPlayer=controller,videoMode=videoMode,pipSupported=pipSupported,onPip={if(!onPip())android.widget.Toast.makeText(context,"Janela flutuante indisponível. Confira a permissão no Android.",android.widget.Toast.LENGTH_SHORT).show()},canVideo=NativeMusicCatalog.enabled&&nowOpenRef?.let(::musicHitFromRef)!=null,
                embeddedVideo=embeddedVideo,embeddedSession=embeddedSession,embeddedAudioPaused=!playing&&!playRequested,
                videoQuality=videoQuality,onVideoQuality={quality->controller?.let{p->
                    val item=p.currentMediaItem
                    if(item!=null&&item.isNeroVideo()&&quality!=item.videoQuality()){
                        p.sendCustomCommand(NeroMediaActions.switchVideo,Bundle().apply{
                            putString("mediaId",item.mediaId);putBoolean("video",true);putInt("quality",quality)
                        })
                    }
                }},
                onVideoToggle={controller?.let{p->
                    val item=p.currentMediaItem
                    val hit=nowOpenRef?.let(::musicHitFromRef)
                    if(embeddedVideo!=null){
                        closeEmbeddedVideo(true)
                    }else if(item!=null&&item.isNeroVideo()){
                        p.sendCustomCommand(NeroMediaActions.switchVideo,Bundle().apply{
                            putString("mediaId",item.mediaId);putBoolean("video",false);putInt("quality",0)
                        })
                    }else if(item!=null&&hit!=null&&!p.isPlayingAd){
                        val selected=YouTubeHit(hit.id,title,artist)
                        resumeAudioFor=null
                        embeddedOwner=item.mediaId
                        embeddedSession=NeroEmbeddedVideoSession(selected,p.contentPosition.coerceAtLeast(0L))
                        p.pause()
                        embeddedVideo=selected
                    }
                }},
                onOriginClick={origin->when(origin.kind){
                    "album"->origin.album()?.let{playerAlbum=it}
                    "artist"->playerArtist=origin.name
                    "chart"->{showQueue=true}
                    "playlist","local_playlist","imported"->{fullPlayer=false;tab=0;libraryPage=when(origin.kind){"playlist"->7;"local_playlist"->1;else->6};librarySelection=origin.id;libraryCreate=false}
                    "favorites"->{fullPlayer=false;tab=2}
                    "search"->{fullPlayer=false;searchSeed=origin.name;searchAutoFocus=false;tab=1}
                    else->showQueue=true
                }},onOpenAlbum={playerAlbum=it},onExploreArtist={term->playerArtist=term},
                onRelatedQueue={queue,index->controller?.let{p->if(queue.isNotEmpty()){p.shuffleModeEnabled=false;p.repeatMode=Player.REPEAT_MODE_OFF;p.setMediaItems(queue,index,0L);p.prepare();p.play()}}},
                favorite=nowId in favorites||onlineFavorites.getOrDefault(emptyList()).any{it.id==nowOpenRef?.id},shuffle=shuffle,repeat=repeat,ready=controller!=null,error=playbackError,nextAvailable=nextAvailable,
                onClose={if(embeddedVideo!=null)closeEmbeddedVideo(true);fullPlayer=false},onFavorite={if(currentTrack!=null)toggle(nowId) else nowOpenRef?.let{toggleOnline(it)}},
                savedPlaylists=savedDestinations,canSave=currentTrack!=null||nowOpenRef!=null,onSave={if(currentTrack!=null)addLocal=currentTrack else addOnline=nowOpenRef},
                onSeek={if(NeroPlaybackAccess.allowed())controller?.seekTo(it)},onPlayPause={controller?.let(::toggleNeroPlayback)},onRetry={controller?.let(::retryNeroPlayback)},
                onPrevious={if(NeroPlaybackAccess.allowed())controller?.let{neroQueueStep(it,false)}},onNext={controller?.let{neroQueueStep(it,true)}} ,
                onShuffle={if(NeroPlaybackAccess.allowed())controller?.let{it.shuffleModeEnabled=!it.shuffleModeEnabled}},
                onRepeat={if(NeroPlaybackAccess.allowed())controller?.let{it.repeatMode=when(it.repeatMode){Player.REPEAT_MODE_OFF->Player.REPEAT_MODE_ALL;Player.REPEAT_MODE_ALL->Player.REPEAT_MODE_ONE;else->Player.REPEAT_MODE_OFF}}},
                onLyrics={showLyrics=true},onQueue={showQueue=true},onEqualizer={showEq=true},
                canRadio=currentTrack!=null||(NativeMusicCatalog.enabled&&nowOpenRef?.let(::musicHitFromRef)!=null),radioBusy=radioBusy,autoplay=autoplay,
                onToggleAutoplay={autoplay=!autoplay;NeroAutoplay.set(context,autoplay)},
                onRadio={
                    if(currentTrack!=null){val next=buildRadio(tracks,favorites,history(context),currentTrack);if(next.isNotEmpty())startRadio(next)}
                    else if(!radioBusy){
                        val seed=nowOpenRef?.let(::musicHitFromRef)
                        val p=controller
                        if(seed!=null&&p!=null){
                            radioBusy=true
                            radioScope.launch{
                                try{
                                    val selectedGenre=p.currentMediaItem?.playbackOrigin()?.takeIf{it.kind=="search"}?.name
                                     val profile=neroContinuity(seed,selectedGenre)
                                     val owner=NeroSupabase.activeUid.value
                                     if(!NeroSupabase.identityReady.value)return@launch
                                     val hidden=runCatching{scopedHiddenSongs(context,owner)}.getOrElse{return@launch}
                                     val rows=onlineRadio(seed,setOf(seed.id)+hidden,selectedGenre)
                                    if(controller===p&&p.currentMediaItem?.mediaId=="youtube:"+seed.id&&NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==owner){
                                        if(rows.isNotEmpty()){
                                            p.shuffleModeEnabled=false;p.repeatMode=Player.REPEAT_MODE_OFF
                                            val seedItem=p.currentMediaItem?:return@launch
                                             val continuation=rows.map{it.queueItem()}.let{items->profile.genreLabel?.let{items.withOrigin(PlaybackOrigin("search",it,""))}?:items}
                                             p.setMediaItems(listOf(seedItem)+continuation,0,0L);p.prepare();p.play()
                                        }else android.widget.Toast.makeText(context,"Nenhuma faixa para a rádio.",android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }catch(e:CancellationException){throw e}catch(_:Exception){android.widget.Toast.makeText(context,"Rádio temporariamente indisponível.",android.widget.Toast.LENGTH_SHORT).show()}
                                finally{radioBusy=false}
                            }
                        }
                    }
                },
                modifier=Modifier.padding(padding)
            )
        } else Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(14.dp))
            if(tab!=1&&tab!=0){
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_nero), null, tint = Color.Unspecified, modifier = Modifier.size(40.dp))
                Text(" NERO", fontSize = 32.sp, fontWeight = FontWeight.Black, color = Color.White)
                Text(" MUSIC", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Green)
                Spacer(Modifier.weight(1f))
                NeroHeaderProfile(onClick={showAccount=true})
                IconButton(onClick = { if (granted) scan++ else request.launch(permission) }) { Icon(Icons.Default.Refresh, "Atualizar biblioteca") }
            }
            Text("O som da sua liberdade.", color = Color.LightGray, fontSize = 13.sp)
            Spacer(Modifier.height(22.dp))
            }
            if(tab==0&&libraryPage!=8){
                Row(verticalAlignment=Alignment.CenterVertically){
                    IconButton(onClick={libraryPage=8;librarySelection=null}){Icon(Icons.Default.ArrowBack,"Voltar à biblioteca")}
                    Text("Sua biblioteca",fontSize=22.sp,fontWeight=FontWeight.Bold)
                }
                BackHandler{libraryPage=8;librarySelection=null}
            }
            if(tab==0&&libraryPage==8){
                PlaylistHub(tracks=tracks,onlineFavoriteCount=onlineFavorites.getOrDefault(emptyList()).size,localFavoriteCount=favorites.size,
                    onAccount={showAccount=true},onFavorites={tab=2},onDownloads={tab=4},onArtist={artist->playerArtist=artist},onAlbum={album->playerAlbum=album},onOpen={page,id->libraryPage=page;librarySelection=id;libraryCreate=false},
                    onSearch={searchSeed="";searchAutoFocus=true;tab=1},onCreate={libraryPage=7;librarySelection=null;libraryCreate=true})
            }else if(tab == 0 && libraryPage == 7) {
                OnlineListsScreen(tracks=tracks,canPlay=controller!=null,offlineState=offlineState,onDownloadPlaylist={rows->radioScope.launch{offlineManager.savePlaylist(rows)}},initialSelection=librarySelection,createOnOpen=libraryCreate,onCreated={libraryCreate=false},onSearch={term->searchSeed=term;searchAutoFocus=false;tab=1},onPlay={queue,index,random->controller?.let{p->
                    if(queue.isNotEmpty()){p.shuffleModeEnabled=random;p.setMediaItems(queue,index.coerceIn(0,queue.lastIndex),0L);p.prepare();p.play()}
                }})
            } else if(tab == 0 && libraryPage == 6) {
                TransferScreen(tracks = tracks, canPlay = controller != null, initialSelection=librarySelection, onPlay = { queue, index, random, origin -> controller?.let { p ->
                    if(queue.isNotEmpty()) { p.shuffleModeEnabled = random; p.setMediaItems(queue.withOrigin(origin), index.coerceIn(0,queue.lastIndex),0L); p.prepare();p.play() }
                } })
            } else if(tab == 0 && libraryPage >= 3) {
                key(libraryPage) {
                    LocalCollectionsScreen(kind = libraryPage, tracks = tracks, granted = granted, canPlay = controller != null,
                        onPermission = { request.launch(permission) }, onPlay = { queue, index -> controller?.let { p ->
                            if(queue.isNotEmpty()) { p.setMediaItems(queue.map { it.mediaItem() }, index.coerceIn(0,queue.lastIndex),0L);p.prepare();p.play() }
                        } })
                }
            } else if(tab == 0 && libraryPage != 0) {
                PersonalLibraryScreen(historyMode = libraryPage == 2, tracks = tracks, granted = granted, initialSelection=librarySelection,
                    canPlay = controller != null, onPermission = { request.launch(permission) },
                    onPlay = { queue, index, origin -> controller?.let { p ->
                        if(queue.isNotEmpty()) { p.shuffleModeEnabled=false; p.setMediaItems(queue.map { it.mediaItem() }.withOrigin(origin), index.coerceIn(0,queue.lastIndex), 0L); p.prepare(); p.play() }
                    } }, onShuffle = { queue, origin -> controller?.let { p ->
                        if(queue.isNotEmpty()) { p.shuffleModeEnabled=true; p.setMediaItems(queue.map{it.mediaItem()}.withOrigin(origin),queue.indices.random(),0L);p.prepare();p.play() }
                    } })
            } else if(tab == 1) {
                key(externalSearchRevision){NeroSearch(tracks=tracks,canPlay=controller!=null,onEnqueue={item,next->android.widget.Toast.makeText(context,enqueueNeroItem(controller,item,next),android.widget.Toast.LENGTH_SHORT).show()},offlineState=offlineState,onNativeSave={hit->if(!NeroPlaybackAccess.allowed())openPremiumOffer()else if(!nativeOfflineAuthorized(hit))android.widget.Toast.makeText(context,"Esta música está disponível para ouvir online.",android.widget.Toast.LENGTH_SHORT).show()else radioScope.launch{offlineManager.saveNative(hit)}},onOfflineOpen={tab=4},onOfflineSave={t->if(!NeroPlaybackAccess.allowed())openPremiumOffer()else radioScope.launch{offlineManager.save(t)}},initialQuery=searchSeed,initialOpenAudio=searchOpenAudio,autoFocus=searchAutoFocus,onExit={searchOpenAudio=false;tab=3},onlineFavoriteIds=onlineFavorites.getOrDefault(emptyList()).map{it.id}.toSet(),onFavorite={toggleOnline(it)},currentId=nowId,currentTitle=title,currentArtist=artist,currentCover=nowOpenRef?.coverUrl,currentPlaying=playing,currentVideo=videoMode,onCurrentToggle={controller?.let(::toggleNeroPlayback)},onOpenPlayer={fullPlayer=true},onNativeQueue={queue,index->controller?.let{p->
                    if(queue.isNotEmpty()){p.shuffleModeEnabled=false;p.repeatMode=Player.REPEAT_MODE_OFF;p.setMediaItems(queue,index,0L);p.prepare();p.play()}
                }},
                    onPlay={track->controller?.let{p->p.setMediaItem(track.mediaItem());p.prepare();p.play()}},
                    onOpenPlay={item->controller?.let{p->p.setMediaItem(item);p.prepare();p.play()}})}
            } else if(tab==2){
                BackHandler{tab=0;libraryPage=8;librarySelection=null}
                FavoritesScreen(offlineState=offlineState,onNativeSave={hit->if(!NeroPlaybackAccess.allowed())openPremiumOffer()else if(!nativeOfflineAuthorized(hit))android.widget.Toast.makeText(context,"Esta música está disponível para ouvir online.",android.widget.Toast.LENGTH_SHORT).show()else radioScope.launch{offlineManager.saveNative(hit)}},onOpenSave={track->if(!NeroPlaybackAccess.allowed())openPremiumOffer()else radioScope.launch{offlineManager.save(track)}},onOfflineOpen={tab=4},localTracks=filtered,online=onlineFavorites.getOrDefault(emptyList()),readError=onlineFavorites.isFailure,canPlay=controller!=null,
                    onLocalRemove={toggle(it.id.toString())},onOnlineRemove={toggleOnline(it)},onSearch={term->searchSeed=term;searchAutoFocus=false;tab=1},onQueue={queue,index->controller?.let{p->
                        if(queue.isNotEmpty()){p.shuffleModeEnabled=false;p.repeatMode=Player.REPEAT_MODE_OFF;p.setMediaItems(queue.withOrigin(PlaybackOrigin("favorites","Músicas curtidas","")),index,0L);p.prepare();p.play()}
                    }})
            } else if(tab==4){
                BackHandler{tab=0;libraryPage=8;librarySelection=null}
                LaunchedEffect(Unit){offlineManager.reload()}
                OfflineLibrary(offlineState,canPlay=controller!=null,onCancelDownload=offlineManager::cancelDownload,onWifiChange=offlineManager::setWifiOnly,onQualityChange=offlineManager::setEconomical,onRemove={id->if(controller?.let{p->(0 until p.mediaItemCount).any{p.getMediaItemAt(it).mediaId==id}}==true)offlineManager.notify("Retire a música da fila antes de remover o download.")else radioScope.launch{offlineManager.remove(id)}},onBrowse={searchOpenAudio=false;searchSeed="";searchAutoFocus=true;tab=1},onPlay={queue,index->controller?.let{p->if(queue.isNotEmpty()){p.shuffleModeEnabled=false;p.repeatMode=Player.REPEAT_MODE_OFF;p.setMediaItems(queue,index,0L);p.prepare();p.play()}}})
            } else if (tab == 3) {
                key(tab) {
                DiscoveryScreen(offline = tab == 4, canPlay = controller != null, livePlayer=controller, searchOnly = tab == 1, localTracks = tracks, favoriteIds = favorites, onlineFavorites=onlineFavorites.getOrDefault(emptyList()), onSearch = { term -> searchSeed=term;searchOpenAudio=false;searchAutoFocus=false;tab=1 }, onSearchFocus={searchSeed="";searchOpenAudio=false;searchAutoFocus=true;tab=1}, onNativeQueue={queue,index->controller?.let{p->
                    if(queue.isNotEmpty()){p.shuffleModeEnabled=false;p.repeatMode=Player.REPEAT_MODE_OFF;p.setMediaItems(queue,index,0L);p.prepare();p.play()}
                }}, onRadio = { queue -> startRadio(queue) }, onPlay = { item ->
                    controller?.let { p -> p.setMediaItem(item); p.prepare(); p.play() }
                })
                }
            } else {
            Text(when(tab) { 1 -> "Buscar músicas"; 2 -> "Favoritos"; else -> "Suas músicas" }, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            if (tab == 1) OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), placeholder = { Text("Música ou artista") }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) })
            if (!granted) {
                Spacer(Modifier.height(24.dp)); Text("Permita o acesso ao áudio do dispositivo para montar sua biblioteca local.")
                Button(onClick = { request.launch(permission) }, modifier = Modifier.padding(top = 12.dp)) { Text("Permitir acesso") }
            } else if (loading) {
                CircularProgressIndicator(Modifier.padding(24.dp))
            } else if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
            else if (filtered.isEmpty()) Text(if (tab == 2) "Suas músicas favoritas aparecem aqui." else "Nenhuma música encontrada.", modifier = Modifier.padding(vertical = 20.dp), color = Color.LightGray)
            else {
                Text("${filtered.size} músicas", color = Color.LightGray, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(filtered, key = { it.id }) { t ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = controller != null) { if(nowId==t.id.toString())fullPlayer=true else play(t) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            LocalArtwork(t, Modifier.size(48.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(t.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (nowId == t.id.toString()) Green else Color.White)
                                Text(t.artist + " · " + timestamp(t.duration), fontSize = 12.sp, color = Color.LightGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                NowTrackStatus(t.id.toString())
                            }
                            IconButton(onClick = { toggle(t.id.toString()) }) { Icon(if (t.id.toString() in favorites) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favoritar ${t.title}", tint = if (t.id.toString() in favorites) Green else Color.LightGray) }
                            QueueAddMenu(controller,t)
                        }
                    }
                }
            }
            }
            if (connectionError) {
                Text("Falha na conexão com o player.", color = MaterialTheme.colorScheme.error)
                TextButton(onClick={retries=0;connectionEpoch++}){Text("Reconectar player")}
            }
            playbackError?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
                TextButton(enabled=controller!=null,onClick={controller?.let(::retryNeroPlayback)}){Text("Tentar novamente")}
            }
        }
    }
    }
}
