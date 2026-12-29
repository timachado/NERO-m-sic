package br.com.timachado.neromusic

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.FilteringMediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.common.MediaItem
import android.net.Uri
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import java.io.IOException
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private var eq: SessionEqualizer? = null
    private var favoriteListener:android.content.SharedPreferences.OnSharedPreferenceChangeListener?=null
    private var replaySampler:NeroReplaySampler?=null
    private val timerScope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val notificationProvider=androidx.media3.session.DefaultMediaNotificationProvider.Builder(this).build()
        notificationProvider.setSmallIcon(R.drawable.ic_nero_notification)
        setMediaNotificationProvider(notificationProvider)
        // Resolve online references on the playback loader, never on the UI thread.
        // Only short-lived resolved addresses are cached in memory.
        val resolved=object:LinkedHashMap<String,Pair<android.net.Uri,Long>>(16,0.75f,true){
            override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<android.net.Uri,Long>>?)=size>16
        }
        val videoPairs=object:LinkedHashMap<String,Pair<NeroVideoPair,Long>>(16,0.75f,true){
            override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<NeroVideoPair,Long>>?)=size>16
        }
        fun videoPair(id:String,quality:Int):NeroVideoPair = synchronized(videoPairs){
            val key="$id:$quality"
            val cached=videoPairs[key]
            val now=android.os.SystemClock.elapsedRealtime()
            if(cached!=null&&now-cached.second in 0L..300000L)cached.first
            else runBlocking{NativeMusicCatalog.resolveVideoPair(id,quality)}.also{
                videoPairs[key]=it to android.os.SystemClock.elapsedRealtime()
            }
        }
        val dataSource=ResolvingDataSource.Factory(DefaultDataSource.Factory(this)){spec->
            val uri=spec.uri
            if(uri.scheme!="nero-music")spec else{
                val id=uri.lastPathSegment.orEmpty()
                if(!NativeMusicCatalog.enabled||uri.host !in setOf("track","video","video-audio")||!Regex("[A-Za-z0-9_-]{11}").matches(id))throw IOException("Fonte musical indisponível")
                val video=uri.host=="video"
                val videoAudio=uri.host=="video-audio"
                val quality=if(video||videoAudio)uri.getQueryParameter("quality")?.toIntOrNull()?.takeIf{it in listOf(0,360,480,720,1080)}?:0 else 0
                if((video||videoAudio)&&uri.getQueryParameter("split")=="1"&&!BuildConfig.NERO_TV_EXPERIMENT){
                    val pair=try{videoPair(id,quality)}catch(e:Exception){throw IOException("Não foi possível carregar o vídeo",e)}
                    spec.withUri(Uri.parse(if(videoAudio)pair.audio else pair.video))
                }else{
                if(videoAudio)throw IOException("Fonte de vídeo indisponível")
                val economical=!video&&economicalStreaming(applicationContext)
                val cacheKey=if(video)"video:$quality:$id" else neroAudioAddressKey(id,economical,neroNetworkKey(applicationContext))
                val cached=synchronized(resolved){resolved[cacheKey]}
                val now=android.os.SystemClock.elapsedRealtime()
                val local=if(!video)nativeOfflineCopy(applicationContext,id)?.item(applicationContext)?.localConfiguration?.uri else null
                val address=if(local!=null)local else if(cached!=null&&now-cached.second in 0L..300000L)cached.first else try{
                    val item=runBlocking{val hit=NativeMusicHit(id,"","",0L);if(video)NativeMusicCatalog.resolveVideo(hit,quality)else NativeMusicCatalog.resolve(hit,economical=economical)}
                    val direct=item.localConfiguration?.uri?:throw IOException("Áudio indisponível")
                    synchronized(resolved){resolved[cacheKey]=direct to android.os.SystemClock.elapsedRealtime()}
                    direct
                }catch(e:Exception){if(!video)throw NeroAudioResolveFailure(e) else throw IOException("Não foi possível carregar a faixa",e)}
                if(BuildConfig.NERO_TV_EXPERIMENT)NeroWebVideoCaster.rememberSource("youtube:"+id,video,address.toString())
                spec.withUri(address)
                }
            }
        }
        // Recovery: use the original Media3 renderer and audio sink.
        NeroPlaybackAccess.update(null,false)
        val defaultFactory=DefaultMediaSourceFactory(this).setDataSourceFactory(dataSource)
        // A denied request is not retried repeatedly by the progressive loader.
        // The existing normal prepare path may be attempted once for the same selection.
        val videoFactory=DefaultMediaSourceFactory(this).setDataSourceFactory(dataSource)
            .setLoadErrorHandlingPolicy(object:DefaultLoadErrorHandlingPolicy(){
                override fun getRetryDelayMsFor(loadErrorInfo:LoadErrorHandlingPolicy.LoadErrorInfo):Long{
                    val chain=generateSequence<Throwable>(loadErrorInfo.exception){it.cause}.take(12).toList()
                    if(neroVideoHttpStatus(chain) in setOf(401,403)||chain.any{it is NeroCompatibleVideoUnavailable})return C.TIME_UNSET
                    return super.getRetryDelayMsFor(loadErrorInfo)
                }
            })
        val audioFactory=DefaultMediaSourceFactory(this).setDataSourceFactory(dataSource)
            .setLoadErrorHandlingPolicy(object:DefaultLoadErrorHandlingPolicy(){
                override fun getRetryDelayMsFor(loadErrorInfo:LoadErrorHandlingPolicy.LoadErrorInfo):Long{
                    val chain=generateSequence<Throwable>(loadErrorInfo.exception){it.cause}.take(12).toList()
                    if(neroVideoHttpStatus(chain) in setOf(401,403,404,410,429)||
                        neroAudioTerminalSource(chain))return C.TIME_UNSET
                    return super.getRetryDelayMsFor(loadErrorInfo)
                }
            })
        val spotGate=NeroAudioSpotGate()
        var spotPlayer:Player?=null
        fun spotClock()=android.os.SystemClock.elapsedRealtime()
        fun spotEligible()=BuildConfig.NERO_AUDIO_SPOT_PILOT&&spotGate.allowed(
            NeroSupabase.activeUid.value,NeroSupabase.identityReady.value,NeroPlaybackAccess.allowed(),spotClock())&&
            spotPlayer?.let{!TogetherFollowerPlayback.owns(it)}==true
        val spotUri=Uri.parse("android.resource://"+packageName+"/"+R.raw.nero_premium_spot)
        val videoSpotUri=Uri.parse("android.resource://"+packageName+"/"+R.raw.nero_premium_video_spot)
        val spotFactory=DefaultMediaSourceFactory(this)
        fun wrapVideoSpot(source:MediaSource):MediaSource{
            if(!BuildConfig.NERO_AUDIO_SPOT_PILOT||NeroPlaybackAccess.allowed())return source
            val loader=NeroLocalSpotLoader(videoSpotUri,spotGate,::spotEligible,::spotClock,video=true)
            loader.setPlayer(spotPlayer)
            return androidx.media3.exoplayer.source.ads.AdsMediaSource(source,
                androidx.media3.datasource.DataSpec(videoSpotUri),Any(),spotFactory,loader,
                androidx.media3.common.AdViewProvider{null})
        }
        val nativeFactory=object:MediaSource.Factory by defaultFactory{
            override fun createMediaSource(mediaItem:MediaItem):MediaSource{
                val uri=mediaItem.localConfiguration?.uri
                if(uri?.scheme=="nero-music"&&uri.host=="track"){
                    val source=audioFactory.createMediaSource(mediaItem)
                    if(!BuildConfig.NERO_AUDIO_SPOT_PILOT||NeroPlaybackAccess.allowed()||nativeOfflineCopy(applicationContext,uri.lastPathSegment.orEmpty())!=null)return source
                    val loader=NeroLocalSpotLoader(spotUri,spotGate,::spotEligible,::spotClock)
                    loader.setPlayer(spotPlayer)
                    return androidx.media3.exoplayer.source.ads.AdsMediaSource(source,
                        androidx.media3.datasource.DataSpec(spotUri),Any(),spotFactory,loader,
                        androidx.media3.common.AdViewProvider{null})
                }
                if(BuildConfig.NERO_TV_EXPERIMENT||uri==null||uri.scheme!="nero-music"||uri.host!="video")
                    return defaultFactory.createMediaSource(mediaItem)
                if(uri.getQueryParameter("split")!="1")return wrapVideoSpot(videoFactory.createMediaSource(mediaItem))
                val audioUri=uri.buildUpon().authority("video-audio").build()
                val audioItem=mediaItem.buildUpon().setUri(audioUri).build()
                val picture=FilteringMediaSource(videoFactory.createMediaSource(mediaItem),C.TRACK_TYPE_VIDEO)
                val sound=FilteringMediaSource(videoFactory.createMediaSource(audioItem),C.TRACK_TYPE_AUDIO)
                return wrapVideoSpot(MergingMediaSource(true,true,picture,sound))
            }
        }
        // Use Media3\u0027s native renderers, audio sink and playlist transitions for recovery.
        // Give streaming a larger reserve after network stalls while retaining
        // Media3's track-dependent byte target and unchanged local-file settings.
        // The foreground service owns the partial wake lock only while active.
        val reserve=NeroStreamingReserve
        val loadControl=DefaultLoadControl.Builder()
            .setBufferDurationsMsForStreaming(reserve.minMs,reserve.maxMs,reserve.startMs,reserve.rebufferMs)
            .setPrioritizeTimeOverSizeThresholdsForStreaming(false)
            .build()
        val player = ExoPlayer.Builder(this).setMediaSourceFactory(nativeFactory)
            .setLoadControl(loadControl).setWakeMode(C.WAKE_MODE_LOCAL)
            .setStuckBufferingDetectionTimeoutMs(reserve.stuckBufferingMs).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
            setPauseAtEndOfMediaItems(false)
            shuffleModeEnabled=true
            repeatMode=Player.REPEAT_MODE_OFF
        }
        spotPlayer=player
        TogetherFollowerPlayback.attach(player)
        if(BuildConfig.NERO_AUDIO_SPOT_PILOT)player.addListener(object:Player.Listener{
            override fun onPositionDiscontinuity(old:Player.PositionInfo,new:Player.PositionInfo,reason:Int){
                val uri=old.mediaItem?.localConfiguration?.uri
                if(spotEligible()&&reason==Player.DISCONTINUITY_REASON_AUTO_TRANSITION&&
                    old.mediaItemIndex!=new.mediaItemIndex&&old.adGroupIndex==C.INDEX_UNSET&&
                    old.positionMs>=30_000L&&uri?.scheme=="nero-music"&&uri.host=="track")
                    spotGate.cadence.complete()
            }
        })
        if(BuildConfig.NERO_AUDIO_SPOT_PILOT)timerScope.launch{
            while(true){
                delay(500L)
                if(player.playWhenReady)spotGate.tick()
            }
        }
        // Observe mid-track interruptions without changing playback state or
        // recording listening history. Intentional seeks and transitions reset it.
        val continuity=NeroInterruptionMeter()
        NeroInterruptionTrace.clear()
        NeroPauseOrigin.clear()
        fun continuityTarget(p:Player)=p.currentMediaItem?.takeUnless{it.isNeroVideo()||p.isPlayingAd}
            ?.let{NeroHandoffTarget(it.mediaId,p.currentMediaItemIndex)}
        player.addListener(object:Player.Listener{
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){
                val target=continuityTarget(player)
                if(!playWhenReady){
                    val origin=NeroPauseOrigin.take(target,android.os.SystemClock.elapsedRealtime())
                    NeroInterruptionTrace.update(continuity.pause(target,reason,player.currentPosition,player.duration,origin))
                }else NeroPauseOrigin.clear()
            }
            override fun onPlaybackSuppressionReasonChanged(reason:Int){
                NeroInterruptionTrace.update(continuity.suppress(continuityTarget(player),reason,player.currentPosition))
            }
            override fun onPositionDiscontinuity(old:Player.PositionInfo,new:Player.PositionInfo,reason:Int){
                if(reason==Player.DISCONTINUITY_REASON_SEEK){
                    NeroPauseOrigin.clear()
                    NeroInterruptionTrace.update(continuity.sample(continuityTarget(player),true,player.isPlaying,
                        player.playWhenReady,false,player.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE,player.currentPosition))
                }
            }
            override fun onPlayerError(error:androidx.media3.common.PlaybackException){
                val chain=generateSequence<Throwable>(error){it.cause}.take(12).toList()
                val stuck=chain.filterIsInstance<StuckPlayerException>().firstOrNull()?.stuckType
                val label=neroEngineFault(error.errorCode,stuck)?:"falha Media3 "+error.errorCode
                NeroInterruptionTrace.update(continuity.failure(continuityTarget(player),label))
            }
            override fun onEvents(p:Player,events:Player.Events){
                val reset=events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
                NeroInterruptionTrace.update(continuity.sample(continuityTarget(p),reset,
                    p.isPlaying,p.playWhenReady,p.playbackState==Player.STATE_BUFFERING,
                    p.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE,p.currentPosition))
            }
        })
        player.addAnalyticsListener(object:AnalyticsListener{
            override fun onAudioUnderrun(eventTime:AnalyticsListener.EventTime,bufferSize:Int,
                bufferSizeMs:Long,elapsedSinceLastFeedMs:Long){
                if(eventTime.windowIndex==player.currentMediaItemIndex&&player.isPlaying&&
                    elapsedSinceLastFeedMs>=250L)
                    NeroInterruptionTrace.update(continuity.underrun(continuityTarget(player),player.currentPosition))
            }
        })
        player.addListener(object:Player.Listener{
            override fun onMediaItemTransition(mediaItem:androidx.media3.common.MediaItem?,reason:Int){
                if(reason!=Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)neroResetTempoPitch(player)
            }
        })
        if(BuildConfig.FULL_FEATURES) {
            eq = SessionEqualizer(applicationContext)
            player.addListener(object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) { eq?.attach(audioSessionId) }
                override fun onPlaybackStateChanged(playbackState:Int) {
                    if(playbackState==Player.STATE_READY) eq?.attach(player.audioSessionId)
                }
                override fun onIsPlayingChanged(isPlaying:Boolean) {
                    if(isPlaying) eq?.attach(player.audioSessionId)
                }
            })
            eq?.attach(player.audioSessionId)
        }
        replaySampler=NeroReplaySampler(applicationContext,player,timerScope)
        NeroVideoDiagnostics.clear()
        NeroAudioReport.clear()
        val audioRetry=NeroAudioRetryBudget()
        val engineRetry=NeroEngineRecoveryBudget()
        var engineRecovery:Job?=null
        var enginePlayed:NeroHandoffTarget?=null
        var recovery:Job?=null
        var stablePlayback:Job?=null
        var playedAudio:NeroAudioSelection?=null
        fun currentAudioSelection():NeroAudioSelection?{
            if(player.isPlayingAd)return null
            val item=player.currentMediaItem?:return null
            val uri=item.localConfiguration?.uri?:return null
            return if(!item.isNeroVideo()&&uri.scheme=="nero-music"&&uri.host=="track"&&
                item.mediaId.startsWith("youtube:"))NeroAudioSelection(item.mediaId,player.currentMediaItemIndex) else null
        }
        player.addListener(object:Player.Listener{
            override fun onEvents(p:Player,events:Player.Events){
                val currentAudio=currentAudioSelection()
                val target=continuityTarget(p)
                engineRetry.select(target)
                if(enginePlayed!=target)enginePlayed=null
                if(target!=null&&p.isPlaying)enginePlayed=target
                if(target==null||!p.playWhenReady||p.playerError==null||
                    p.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE){
                    engineRecovery?.cancel();engineRecovery=null
                }
                audioRetry.select(currentAudio)
                if(currentAudio!=playedAudio)playedAudio=null
                if(currentAudio!=null&&p.isPlaying)playedAudio=currentAudio
                val audioItem=p.currentMediaItem?.takeIf{!it.isNeroVideo()}
                NeroAudioReport.retain(audioItem?.mediaId,p.currentMediaItemIndex,p.playerError?.errorCode,
                    p.playbackState==Player.STATE_IDLE)
                if(currentAudio==null||!p.playWhenReady||p.playerError==null){
                    recovery?.cancel()
                    recovery=null
                }
                if(!p.isPlaying || events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)){
                    stablePlayback?.cancel()
                    stablePlayback=null
                }
                if(currentAudio!=null&&p.isPlaying&&stablePlayback==null){
                    val start=p.currentPosition
                    stablePlayback=timerScope.launch{
                        delay(30000)
                        if(player.isPlaying&&currentAudioSelection()==currentAudio&&player.currentPosition-start>=15000L)
                            audioRetry.recovered(currentAudio)
                    }
                }
                val item=p.currentMediaItem
                val diagnostic=NeroVideoDiagnostics.current.value
                if(diagnostic!=null&&(item==null||item.mediaId!=diagnostic.mediaId||!item.isNeroVideo()||item.videoQuality()!=diagnostic.quality||p.playbackState==Player.STATE_READY)){
                    NeroVideoDiagnostics.clear()
                }
            }
            override fun onPlayerError(error:androidx.media3.common.PlaybackException){
                val item=player.currentMediaItem
                if(item!=null&&item.isNeroVideo())NeroVideoDiagnostics.record(item.mediaId,item.videoQuality(),error)
                else NeroVideoDiagnostics.clear()
                synchronized(resolved){resolved.clear()}
                val clearVideoCache=timerScope.launch(Dispatchers.IO){synchronized(videoPairs){videoPairs.clear()}}
                if(BuildConfig.NERO_TV_EXPERIMENT)NeroWebVideoCaster.clearSources()
                // Restore the original single-source native path. Retry once with
                // separated tracks only when the source lacks a combined format.
                val uri=item?.localConfiguration?.uri
                val chain=generateSequence<Throwable>(error){it.cause}.take(12).toList()
                val missingCombined=chain.any{it is NeroCompatibleVideoUnavailable}
                val http=neroVideoHttpStatus(chain)
                if(!BuildConfig.NERO_TV_EXPERIMENT&&item!=null&&item.isNeroVideo()&&uri!=null&&
                    uri.scheme=="nero-music"&&uri.host=="video"&&
                    http !in setOf(401,403,404,410,429)&&!neroAudioTerminalSource(chain)&&
                    neroNativeSplitFallbackAllowed(missingCombined,uri.getQueryParameter("split")=="1",player.playWhenReady)&&
                    !TogetherFollowerPlayback.owns(player)){
                    val index=player.currentMediaItemIndex
                    val position=player.currentPosition.coerceAtLeast(0L)
                    timerScope.launch{
                        // Never re-enter the player from its error callback.
                        clearVideoCache.join()
                        delay(1L)
                        if(player.currentMediaItem!=item||player.currentMediaItemIndex!=index||
                            player.playerError!==error||!player.playWhenReady||TogetherFollowerPlayback.owns(player)||
                            index !in 0 until player.mediaItemCount)return@launch
                        val replacement=item.buildUpon().setUri(uri.buildUpon().appendQueryParameter("split","1").build()).build()
                        val queue=(0 until player.mediaItemCount).map{if(it==index)replacement else player.getMediaItemAt(it)}
                        NeroVideoDiagnostics.clear()
                        player.stop()
                        player.setMediaItems(queue,index,position)
                        player.prepare()
                        player.playWhenReady=true
                    }
                }
                // Access denial is not a transient transport failure. Do not
                // automatically re-prepare a denied video or change its source.
                // Online audio: retry ordinary prepare of the same item after a
                // recoverable load error, including automatic queue transitions.
                // No source substitution, skipped track, altered permissions or play() call.
                val audioSelection=currentAudioSelection()
                recovery?.cancel()
                if(item!=null&&!item.isNeroVideo())NeroAudioReport.record(item.mediaId,error.errorCode,http,chain,player.currentMediaItemIndex)
                else NeroAudioReport.clear()
                // Media3 reports a genuine stalled motor or audio-output failure separately
                // from network errors. Restore only the same already-playing item, at most once.
                // Recovery never starts playback when a pause/suppression has removed play intent.
                engineRecovery?.cancel()
                val engineTarget=continuityTarget(player)
                val stuckType=chain.filterIsInstance<StuckPlayerException>().firstOrNull()?.stuckType
                val engineFault=neroEngineFault(error.errorCode,stuckType)
                val engineBlocked=http!=null||chain.any{it is SecurityException}||
                    neroAudioTerminalSource(chain)||TogetherFollowerPlayback.owns(player)||
                    NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}==true
                val failurePosition=player.currentPosition.coerceAtLeast(0L)
                if(engineTarget!=null&&item!=null&&engineRetry.claim(engineTarget,
                    enginePlayed==engineTarget&&failurePosition>=1500L,player.playWhenReady,
                    player.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                    engineBlocked,engineFault)){
                    engineRecovery=timerScope.launch{
                        delay(1200L)
                        fun valid()=continuityTarget(player)==engineTarget&&player.currentMediaItem==item&&
                            player.playerError===error&&player.playbackState==Player.STATE_IDLE&&player.playWhenReady&&
                            kotlin.math.abs(player.currentPosition-failurePosition)<500L&&
                            player.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE&&
                            !TogetherFollowerPlayback.owns(player)&&
                            NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}!=true
                        val limit=android.os.SystemClock.elapsedRealtime()+20000L
                        // Offline/local audio does not need an internet connection to rebuild its output.
                        while(audioSelection!=null&&valid()&&!neroNetworkUsable(applicationContext)){
                            if(android.os.SystemClock.elapsedRealtime()>=limit)return@launch
                            delay(500L)
                        }
                        if(valid())player.prepare()
                    }
                }
                val midTrack=audioSelection!=null&&playedAudio==audioSelection&&player.currentPosition>=1500L
                if(engineFault==null&&audioSelection!=null&&item!=null&&!TogetherFollowerPlayback.owns(player)&&
                    player.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE&&
                    NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}!=true&&
                    !neroAudioTerminalSource(chain)&&audioRetry.tryUse(audioSelection,error.errorCode,http,
                        chain.any{it is IOException},chain.any{it is SecurityException},player.playWhenReady,midTrack)){
                    val retryDelay=audioRetry.retryDelayMs()
                    recovery=timerScope.launch{
                        fun valid()=neroCanRecoverAudio(
                            currentAudioSelection()==audioSelection&&player.currentMediaItem==item,
                            player.playerError===error,player.playbackState==Player.STATE_IDLE,
                            player.playWhenReady,TogetherFollowerPlayback.owns(player),
                            NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}==true)&&
                            player.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE
                        delay(retryDelay)
                        // A short handover can last longer than the original retry delay.
                        // Wait without making network requests. Never restart after a pause.
                        val limit=android.os.SystemClock.elapsedRealtime()+(if(midTrack)20000L else 12000L)
                        while(valid()&&!neroNetworkUsable(applicationContext)){
                            if(android.os.SystemClock.elapsedRealtime()>=limit)return@launch
                            delay(500L)
                        }
                        if(valid())player.prepare()
                    }
                }
                // Do not log URLs, credentials, titles or identifiers.
                android.util.Log.w("NeroPlayback", "Playback error: "+error.errorCodeName+" / "+error.cause?.javaClass?.simpleName)
            }
        })
        var lastRecorded: String? = null
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                if(events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) lastRecorded = null
                if(events.contains(Player.EVENT_IS_PLAYING_CHANGED)||events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)||events.contains(Player.EVENT_POSITION_DISCONTINUITY))NeroResumeStore.save(applicationContext,p)
                if(!p.isPlaying||p.isPlayingAd) return
                val id = p.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return
                if(lastRecorded == id) return
                val title = p.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: return
                val artist = p.mediaMetadata.artist?.toString().orEmpty()
                val owner=NeroSupabase.activeUid.value
                if(!NeroSupabase.identityReady.value)return
                if(owner==null)recordListening(applicationContext,id,title,artist)
                else{
                    val ref=p.currentMediaItem?.let{openRefFromItem(it)?:youtubeRefFromItem(it)}
                    if(ref!=null&&portableRef(ref)){
                        val at=System.currentTimeMillis()
                        NeroLocalRecent.record(applicationContext,owner,ref,at)
                        if(NeroAccountSync.historyEnabled(applicationContext,owner))timerScope.launch{
                            try{NeroAccountSync.recordHistory(applicationContext,owner,ref,at)}
                            catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){}
                        }
                    }
                }
                lastRecorded = id
            }
        })
        var autoplayJob:Job?=null
        var handoffJob:Job?=null
        val handoffEvents=NeroHandoffEvents()
        var automaticItem:MediaItem?=null
        var automaticIndex=-1
        var lastPauseReason:Int?=null
        NeroQueueTrace.clear()
        fun timerExpired()=NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}==true
        fun handoffClock()=android.os.SystemClock.elapsedRealtime()
        fun handoffTarget(p:Player):NeroHandoffTarget?=p.currentMediaItem?.takeUnless{p.isPlayingAd}?.let{NeroHandoffTarget(it.mediaId,p.currentMediaItemIndex)}
        // At most one extension per end event. A user pause, replacement or repeat
        // change invalidates the pending extension.
        player.addListener(object:Player.Listener{
            override fun onPlaybackStateChanged(state:Int){
                if(state!=Player.STATE_ENDED){autoplayJob?.cancel();return}
                // A remaining queued item takes precedence over radio extension.
                if(neroContinueQueuedAudio(player.playWhenReady,player.hasNextMediaItem(),
                    player.currentMediaItem?.isNeroVideo()==true,TogetherFollowerPlayback.owns(player),
                    NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}==true)){
                    val endedItem=player.currentMediaItem
                    val endedIndex=player.currentMediaItemIndex
                    autoplayJob?.cancel()
                    autoplayJob=timerScope.launch{
                        delay(1L)
                        if(player.playbackState==Player.STATE_ENDED&&player.currentMediaItem==endedItem&&
                            player.currentMediaItemIndex==endedIndex&&neroContinueQueuedAudio(player.playWhenReady,
                                player.hasNextMediaItem(),player.currentMediaItem?.isNeroVideo()==true,
                                TogetherFollowerPlayback.owns(player),NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}==true)){
                            // Release the reference before the seek's synchronous event callbacks.
                            autoplayJob=null
                            player.seekToNextMediaItem()
                            if(player.playerError==null&&player.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE&&
                                player.currentMediaItem?.isNeroVideo()==false&&!TogetherFollowerPlayback.owns(player)&&!timerExpired()){
                                if(player.playbackState==Player.STATE_IDLE)player.prepare()
                                player.play()
                            }
                        }
                    }
                    return
                }
                if(TogetherFollowerPlayback.owns(player)||player.currentMediaItem?.isNeroVideo()==true||!NativeMusicCatalog.enabled||!NeroAutoplay.enabled(applicationContext)||!player.playWhenReady||
                    player.repeatMode!=Player.REPEAT_MODE_OFF||NeroSleepTimer.deadline.value!=null)return
                val seedItem=player.currentMediaItem?:return
                val seed=youtubeRefFromItem(seedItem)?.let(::musicHitFromRef)?:return
                if(!NeroSupabase.identityReady.value)return
                val owner=NeroSupabase.activeUid.value
                val selectedGenre=seedItem.playbackOrigin()?.takeIf{it.kind=="search"}?.name
                val profile=neroContinuity(seed,selectedGenre)
                if(profile.genres.isEmpty())return
                val ids=(0 until player.mediaItemCount).map{player.getMediaItemAt(it).mediaId}
                val excluded=(ids+history(applicationContext).map{it.id}+runCatching{scopedHiddenSongs(applicationContext,owner)}.getOrElse{return}).map{it.removePrefix("youtube:")}.toSet()
                autoplayJob?.cancel()
                autoplayJob=timerScope.launch{
                    try{
                        val next=onlineRadio(seed,excluded,selectedGenre).take(10)
                        if(next.isEmpty()||!NeroAutoplay.enabled(applicationContext)||!player.playWhenReady||
                            player.playbackState!=Player.STATE_ENDED||player.repeatMode!=Player.REPEAT_MODE_OFF||
                            NeroSleepTimer.deadline.value!=null||TogetherFollowerPlayback.owns(player)||
                            !NeroSupabase.identityReady.value||NeroSupabase.activeUid.value!=owner||
                            player.currentMediaItem!=seedItem||
                            (0 until player.mediaItemCount).map{player.getMediaItemAt(it).mediaId}!=ids)return@launch
                        val hiddenNow=runCatching{scopedHiddenSongs(applicationContext,owner)}.getOrElse{return@launch}
                        val valid=next.filter{it.id !in hiddenNow&&profile.accepts(it)}
                        if(valid.isEmpty())return@launch
                        val continuation=valid.map{it.queueItem()}.let{items->
                            profile.genreLabel?.let{items.withOrigin(PlaybackOrigin("search",it,""))}?:items
                        }
                        // Timeline changes notify listeners synchronously. Do not cancel
                        // the very coroutine that is committing the new queue.
                        autoplayJob=null
                        player.setMediaItems(listOf(seedItem)+continuation,1,0L)
                        player.prepare()
                        player.play()
                    }catch(e:CancellationException){throw e}catch(_:Exception){/* End normally if no more tracks can be found. */}
                }
            }
            private fun registerAutomatic(mediaItem:MediaItem?){
                val previous=handoffEvents.current(handoffClock())?.serial
                handoffEvents.transition(handoffTarget(player),Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
                    player.playWhenReady,handoffClock())
                automaticItem=mediaItem
                automaticIndex=player.currentMediaItemIndex
                if(previous!=handoffEvents.current(handoffClock())?.serial){handoffJob?.cancel();handoffJob=null}
            }
            override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int){
                // Some native transitions publish the position change before the media-item callback.
                if(reason==Player.DISCONTINUITY_REASON_AUTO_TRANSITION&&oldPosition.mediaItemIndex!=newPosition.mediaItemIndex)
                    registerAutomatic(player.currentMediaItem)
                else if(reason==Player.DISCONTINUITY_REASON_SEEK){
                    handoffEvents.cancel()
                    handoffJob?.cancel();handoffJob=null
                }
            }
            override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){
                if(reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO){
                    registerAutomatic(mediaItem)
                }else{
                    handoffEvents.cancel()
                    automaticItem=null
                    automaticIndex=-1
                    NeroQueueTrace.clear()
                    handoffJob?.cancel();handoffJob=null
                }
                android.util.Log.d("NeroPlayback","transition reason="+reason+" state="+player.playbackState+
                    " requested="+player.playWhenReady+" suppression="+player.playbackSuppressionReason)
            }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){
                handoffEvents.intent(playWhenReady,reason,handoffTarget(player),handoffClock())
                lastPauseReason=if(playWhenReady)null else reason
                if(!playWhenReady){
                    autoplayJob?.cancel()
                    if(reason!=Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM){handoffJob?.cancel();handoffJob=null}
                }
                android.util.Log.d("NeroPlayback","intent="+playWhenReady+" reason="+reason+
                    " state="+player.playbackState+" suppression="+player.playbackSuppressionReason)
            }
            override fun onPlayerError(error:androidx.media3.common.PlaybackException){
                // Never let a handoff ticket become an error-recovery or access retry.
                handoffEvents.cancel()
                handoffJob?.cancel();handoffJob=null
            }
            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason:Int){
                if(playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE){
                    handoffEvents.cancel()
                    handoffJob?.cancel();handoffJob=null
                }
            }
            override fun onEvents(p:Player,events:Player.Events){
                if(p.isPlayingAd){handoffEvents.cancel();handoffJob?.cancel();handoffJob=null;return}
                val current=p.currentMediaItem
                if(current!=null&&current==automaticItem&&p.currentMediaItemIndex==automaticIndex&&
                    !p.isPlaying&&p.playerError==null&&p.currentPosition<1500L&&
                    (!p.playWhenReady||p.playbackState==Player.STATE_IDLE)){
                    NeroQueueTrace.record(current.mediaId,lastPauseReason,p.playbackState,p.playbackSuppressionReason)
                }else if(p.isPlaying||current!=automaticItem||p.playerError!=null)NeroQueueTrace.clear()
                val initial=handoffEvents.current(handoffClock())?:return
                if(handoffJob?.isActive==true)return
                handoffJob=timerScope.launch{
                    // Do not consume a transition merely because the first callback still
                    // says READY/BUFFERING. Observe the settled selection and later changes.
                    delay(40L)
                    val progress=NeroHandoffProgress()
                    while(true){
                        val ticket=handoffEvents.current(handoffClock())?:break
                        if(ticket.serial!=initial.serial)break
                        if(handoffTarget(p)!=ticket.target||p.playerError!=null||
                            p.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE||
                            p.currentMediaItem?.isNeroVideo()!=false||TogetherFollowerPlayback.owns(p)||timerExpired()){
                            handoffEvents.finish(ticket.serial)
                            break
                        }
                        if(progress.confirmed(p.isPlaying,p.currentPosition,handoffClock())){
                            handoffEvents.finish(ticket.serial)
                            break
                        }
                        val next=neroHandoffAction(ticket.automatic,ticket.endPause,p.playWhenReady,p.playbackState,
                            p.hasNextMediaItem(),false,false,false,false,false,carriedIntent=true)
                        if(next!=NeroHandoffAction.NONE&&handoffEvents.claim(ticket.serial)){
                            autoplayJob?.cancel();autoplayJob=null
                            if(next==NeroHandoffAction.ADVANCE_QUEUE){
                                // An end-of-item pause may need to advance the old item.
                                // Release the old ticket before the seek's synchronous callbacks.
                                handoffEvents.finish(ticket.serial)
                                handoffJob=null
                                p.seekToNextMediaItem()
                                if(p.currentMediaItem!=null&&p.playerError==null&&
                                    p.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE&&
                                    p.currentMediaItem?.isNeroVideo()==false&&!TogetherFollowerPlayback.owns(p)&&!timerExpired()){
                                    if(p.playbackState==Player.STATE_IDLE)p.prepare()
                                    p.play()
                                }
                                break
                            }
                            // An idle, error-free newly selected item needs prepare; a
                            // lost play intent needs play. Never select a different source.
                            if(p.playbackState==Player.STATE_IDLE)p.prepare()
                            if(handoffEvents.current(handoffClock())?.serial==ticket.serial&&handoffTarget(p)==ticket.target&&
                                p.playerError==null&&p.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE&&
                                !TogetherFollowerPlayback.owns(p)&&!timerExpired())p.play()
                            android.util.Log.d("NeroPlayback","queued handoff="+next+" requested="+p.playWhenReady)
                        }
                        delay(150L)
                    }
                }
            }
        })
        timerScope.launch {
            NeroSleepTimer.deadline.collectLatest { deadline ->
                if(deadline!=null){
                    delay((deadline-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                    if(NeroSleepTimer.deadline.value==deadline){player.pause();NeroSleepTimer.cancel()}
                }
            }
        }
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        session = MediaLibrarySession.Builder(this, player, NeroCarLibrary(applicationContext,timerScope)).setSessionActivity(activity).build()
        // Refresh the existing native media notification after genuine playback transitions.
        // Never manufacture a playing state, start playback, or create another notification.
        // Let Media3 finish its normal state propagation before the single refresh.
        var shadeRefresh: Job? = null
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                if (!events.contains(Player.EVENT_IS_PLAYING_CHANGED) &&
                    !events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) return
                shadeRefresh?.cancel()
                if (!p.isPlaying) return
                val expected = session ?: return
                shadeRefresh = timerScope.launch {
                    delay(250L)
                    if (session !== expected || !p.isPlaying || !isPlaybackOngoing()) return@launch
                    // Already in foreground: no additional service start or permission.
                    try {
                        onUpdateNotification(expected, true)
                    } catch (e: IllegalStateException) {
                        android.util.Log.w("NeroPlayback", "Native media refresh deferred: " + e.javaClass.simpleName)
                    }
                }
            }
        })
        var lastLayout=emptyList<androidx.media3.session.CommandButton>()
        fun refreshLayout(){
            val layout=NeroMediaActions.layout(applicationContext,player)
            if(layout!=lastLayout){lastLayout=layout;session?.setCustomLayout(layout)}
        }
        favoriteListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
            if(key=="favorites"||key=="online_favorite_revision")refreshLayout()
        }
        getSharedPreferences("nero_library",0).registerOnSharedPreferenceChangeListener(favoriteListener)
        refreshLayout()
        player.addListener(object:Player.Listener{
            override fun onEvents(p:Player,events:Player.Events){
                if(events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)||events.contains(Player.EVENT_REPEAT_MODE_CHANGED)||events.contains(Player.EVENT_TIMELINE_CHANGED))refreshLayout()
            }
        })
        fun applyPlaybackPolicy(){
            if(!NeroPlaybackAccess.allowed()){
                neroResetTempoPitch(player)
                if(!player.shuffleModeEnabled)player.shuffleModeEnabled=true
                if(player.repeatMode!=Player.REPEAT_MODE_OFF)player.repeatMode=Player.REPEAT_MODE_OFF
            }
            session?.let{active->
                active.connectedControllers.forEach{controller->
                    active.setAvailableCommands(controller,NeroPlaybackAccess.sessionCommands(),NeroPlaybackAccess.commands())
                }
            }
            refreshLayout()
            NeroWidgetState.refresh(applicationContext,true)
        }
        // Recheck on identity changes and periodically while the media session exists.
        // A failed verification leaves playback available in Free mode.
        timerScope.launch{
            combine(NeroSupabase.activeUid,NeroSupabase.identityReady){uid,ready->uid to ready}
                .collectLatest{(uid,ready)->
                    spotGate.reset(uid)
                    NeroPlaybackAccess.update(null,false)
                    applyPlaybackPolicy()
                    if(ready&&uid==null)spotGate.verify(null,NeroSubscriptionPhase.FREE,Long.MAX_VALUE-60_000L)
                    if(ready&&uid!=null){
                        while(true){
                            val verified=verifiedPremium(applicationContext,uid)
                            if(!NeroSupabase.identityReady.value||NeroSupabase.activeUid.value!=uid)break
                            NeroPlaybackAccess.update(uid,verified)
                            applyPlaybackPolicy()
                            if(BuildConfig.NERO_AUDIO_SPOT_PILOT){
                                val phase=if(verified)NeroSubscriptionPhase.ACTIVE else try{
                                    readNeroSubscription(applicationContext,uid)?.phase?:NeroSubscriptionPhase.UNKNOWN
                                }catch(e:CancellationException){throw e}catch(_:Exception){NeroSubscriptionPhase.UNKNOWN}
                                if(NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==uid)
                                    spotGate.verify(uid,phase,spotClock())
                            }
                            delay(40_000L)
                        }
                    }
                }
        }
        NeroWidgetState.attach(applicationContext,player)
        player.addListener(object:Player.Listener{
            override fun onEvents(p:Player,events:Player.Events){
                if(!NeroPlaybackAccess.allowed()){
                    neroResetTempoPitch(p)
                    if(!p.shuffleModeEnabled)p.shuffleModeEnabled=true
                    if(p.repeatMode!=Player.REPEAT_MODE_OFF)p.repeatMode=Player.REPEAT_MODE_OFF
                }
                NeroWidgetState.refresh(applicationContext)
            }
        })
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        session.takeIf{
            controllerInfo.uid==android.os.Process.myUid()||controllerInfo.isTrusted||
                // Media3 1.5.1 routes the legacy browser through an anonymous placeholder.
                // This only selects the session; NeroCarLibrary.onConnect still authenticates
                // the actual caller and every external library/playback command.
                (controllerInfo.packageName==MediaSession.ControllerInfo.LEGACY_CONTROLLER_PACKAGE_NAME&&controllerInfo.uid<0)
        }
    // Dismissing the task is an explicit exit. Home and screen lock do not call this.
    override fun onTaskRemoved(rootIntent: Intent?) {
        NeroSleepTimer.cancel()
        session?.player?.let { player ->
            NeroResumeStore.save(applicationContext,player)
            player.pause()
            // IDLE removes Media3's active notification. Retain the timeline
            // until release so SystemUI can convert its titled card to resumption.
            player.stop()
        }
        // Keep the session valid until Android destroys the service.
        pauseAllPlayersAndStopSelf()
    }
    private fun closePlayback() {
        favoriteListener?.let{getSharedPreferences("nero_library",0).unregisterOnSharedPreferenceChangeListener(it)};favoriteListener=null
        TogetherFollowerPlayback.detach()
        NeroQueueTrace.clear()
        NeroInterruptionTrace.clear()
        NeroPauseOrigin.clear()
        NeroAudioReport.clear()
        NeroVideoDiagnostics.clear()
        replaySampler?.close();replaySampler=null
        timerScope.cancel(); NeroPlaybackAccess.update(null,false); NeroSleepTimer.cancel()
        eq?.close(); eq = null
        NeroWidgetState.detach(applicationContext)
        val active=session
        session=null
        active?.let { val player=it.player; it.release(); player.release() }
    }
    override fun onDestroy() {
        if(BuildConfig.NERO_TV_EXPERIMENT)NeroWebVideoCaster.clearSources()
        closePlayback()
        super.onDestroy()
    }
}
