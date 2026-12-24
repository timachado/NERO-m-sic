package br.com.timachado.neromusic

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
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
        val nativeFactory=object:MediaSource.Factory by defaultFactory{
            override fun createMediaSource(mediaItem:MediaItem):MediaSource{
                val uri=mediaItem.localConfiguration?.uri
                if(uri?.scheme=="nero-music"&&uri.host=="track")return audioFactory.createMediaSource(mediaItem)
                if(BuildConfig.NERO_TV_EXPERIMENT||uri==null||uri.scheme!="nero-music"||uri.host!="video")
                    return defaultFactory.createMediaSource(mediaItem)
                if(uri.getQueryParameter("split")!="1")return videoFactory.createMediaSource(mediaItem)
                val audioUri=uri.buildUpon().authority("video-audio").build()
                val audioItem=mediaItem.buildUpon().setUri(audioUri).build()
                val picture=FilteringMediaSource(videoFactory.createMediaSource(mediaItem),C.TRACK_TYPE_VIDEO)
                val sound=FilteringMediaSource(videoFactory.createMediaSource(audioItem),C.TRACK_TYPE_AUDIO)
                return MergingMediaSource(true,true,picture,sound)
            }
        }
        // Use Media3\u0027s native renderers, audio sink and playlist transitions for recovery.
        val player = ExoPlayer.Builder(this).setMediaSourceFactory(nativeFactory).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
            setPauseAtEndOfMediaItems(false)
            shuffleModeEnabled=true
            repeatMode=Player.REPEAT_MODE_OFF
        }
        TogetherFollowerPlayback.attach(player)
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
        val videoRetry=NeroVideoRetryBudget()
        NeroAudioReport.clear()
        val audioRetry=NeroAudioRetryBudget()
        var recovery:Job?=null
        var stablePlayback:Job?=null
        fun currentAudioSelection():NeroAudioSelection?{
            val item=player.currentMediaItem?:return null
            val uri=item.localConfiguration?.uri?:return null
            return if(!item.isNeroVideo()&&uri.scheme=="nero-music"&&uri.host=="track"&&
                item.mediaId.startsWith("youtube:"))NeroAudioSelection(item.mediaId,player.currentMediaItemIndex) else null
        }
        fun currentVideoSelection():NeroVideoSelection?{
            val item=player.currentMediaItem?:return null
            return if(item.isNeroVideo())NeroVideoSelection(item.mediaId,item.videoQuality(),player.currentMediaItemIndex) else null
        }
        player.addListener(object:Player.Listener{
            override fun onEvents(p:Player,events:Player.Events){
                videoRetry.select(currentVideoSelection())
                val currentAudio=currentAudioSelection()
                audioRetry.select(currentAudio)
                if(currentAudio==null||p.playbackState==Player.STATE_READY||events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION))NeroAudioReport.clear()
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
                val selection=currentVideoSelection()
                if(!BuildConfig.NERO_TV_EXPERIMENT&&item!=null&&item.isNeroVideo()&&uri!=null&&
                    uri.scheme=="nero-music"&&uri.host=="video"&&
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
                }else if(!BuildConfig.NERO_TV_EXPERIMENT&&item!=null&&uri?.scheme=="nero-music"&&uri.host=="video"&&
                    selection!=null&&!TogetherFollowerPlayback.owns(player)&&
                    videoRetry.tryUse(selection,http,player.playWhenReady)){
                    // One normal retry, same selected item, position, permissions and source path.
                    // Never switch source/identity or retry a continuing denial automatically.
                    timerScope.launch{
                        clearVideoCache.join()
                        delay(250L)
                        if(currentVideoSelection()!=selection||player.currentMediaItem!=item||
                            player.playerError!==error||player.playbackState!=Player.STATE_IDLE||
                            !player.playWhenReady||TogetherFollowerPlayback.owns(player))return@launch
                        NeroVideoDiagnostics.clear()
                        player.prepare()
                    }
                }
                // Online audio: retry one ordinary prepare of the same item after a
                // recoverable load error, including automatic queue transitions.
                // No source substitution, skipped track, altered permissions or play() call.
                val audioSelection=currentAudioSelection()
                recovery?.cancel()
                if(audioSelection!=null)NeroAudioReport.record(audioSelection.mediaId,error.errorCode,http,chain)
                else NeroAudioReport.clear()
                if(audioSelection!=null&&item!=null&&!TogetherFollowerPlayback.owns(player)&&
                    NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}!=true&&
                    !neroAudioTerminalSource(chain)&&audioRetry.tryUse(audioSelection,error.errorCode,http,
                        chain.any{it is IOException},chain.any{it is SecurityException},player.playWhenReady)){
                    recovery=timerScope.launch{
                        fun valid()=neroCanRecoverAudio(
                            currentAudioSelection()==audioSelection&&player.currentMediaItem==item,
                            player.playerError===error,player.playbackState==Player.STATE_IDLE,
                            player.playWhenReady,TogetherFollowerPlayback.owns(player),
                            NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}==true)
                        delay(650L)
                        // A short handover can last longer than the original retry delay.
                        // Wait without making network requests. Never restart after a pause.
                        val limit=android.os.SystemClock.elapsedRealtime()+12000L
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
                if(!p.isPlaying) return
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
        // A single continuation owner handles both native queue boundaries and
        // recommendation extension. An END_OF_MEDIA_ITEM pause is not user intent.
        var continuationJob:Job?=null
        val completionIntent=NeroCompletionIntent()
        var endedAttempt:Pair<MediaItem,Int>?=null
        var automaticItem:MediaItem?=null
        var automaticIndex=-1
        var lastPauseReason:Int?=null
        NeroQueueTrace.clear()
        fun timerExpired()=NeroSleepTimer.deadline.value?.let{it<=android.os.SystemClock.elapsedRealtime()}==true
        fun cancelContinuation(){continuationJob?.cancel();continuationJob=null}
        fun trace(detail:String){
            val current=player.currentMediaItem?:return
            NeroQueueTrace.record(current.mediaId,lastPauseReason,player.playbackState,
                player.playbackSuppressionReason,detail,player.mediaItemCount,player.hasNextMediaItem())
        }
        fun blocked()=player.playerError!=null||
            player.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE||
            player.currentMediaItem?.isNeroVideo()!=false||TogetherFollowerPlayback.owns(player)||timerExpired()
        fun radioAllowed()=NativeMusicCatalog.enabled&&NeroAutoplay.enabled(applicationContext)&&
            player.repeatMode==Player.REPEAT_MODE_OFF&&NeroSleepTimer.deadline.value==null
        fun atTail()=neroAtAudioTail(player.currentPosition,player.duration)
        fun atCompletionBoundary()=player.playbackState==Player.STATE_ENDED||
            (completionIntent.endPause&&player.hasNextMediaItem()&&atTail())
        fun nextAction(automatic:Boolean)=neroCompletionAction(
            completionIntent.requested(player.playWhenReady),automatic,completionIntent.endPause,
            player.playbackState,player.hasNextMediaItem(),radioAllowed(),blocked(),atTail())
        player.addListener(object:Player.Listener{
            override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){
                // A different selection invalidates the old job. Native automatic
                // transitions retain any pending end-of-item pause from the same boundary.
                cancelContinuation()
                endedAttempt=null
                completionIntent.transition(reason)
                if(reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO){
                    automaticItem=mediaItem
                    automaticIndex=player.currentMediaItemIndex
                }else{
                    automaticItem=null
                    automaticIndex=-1
                }
                NeroQueueTrace.clear()
                android.util.Log.d("NeroPlayback","transition reason="+reason+" state="+player.playbackState+
                    " requested="+player.playWhenReady+" suppression="+player.playbackSuppressionReason)
            }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){
                completionIntent.intent(playWhenReady,reason)
                lastPauseReason=if(playWhenReady)null else reason
                // In 287 every false callback cancelled the pending end job,
                // including the player's own end-of-item pause.
                if(!playWhenReady&&reason!=Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM){
                    cancelContinuation()
                    endedAttempt=null
                }
                if(playWhenReady)NeroQueueTrace.clear()
                android.util.Log.d("NeroPlayback","intent="+playWhenReady+" reason="+reason+
                    " state="+player.playbackState+" suppression="+player.playbackSuppressionReason)
            }
            override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int){
                if(reason==Player.DISCONTINUITY_REASON_SEEK){
                    completionIntent.cancel()
                    cancelContinuation()
                    endedAttempt=null
                    automaticItem=null
                    automaticIndex=-1
                    NeroQueueTrace.clear()
                }
            }
            override fun onEvents(p:Player,events:Player.Events){
                val item=p.currentMediaItem?:return
                val index=p.currentMediaItemIndex
                val automatic=item==automaticItem&&index==automaticIndex
                if(!atCompletionBoundary()&&endedAttempt!=null){
                    cancelContinuation()
                    endedAttempt=null
                }
                if(p.isPlaying){NeroQueueTrace.clear()}
                if(automatic&&!p.isPlaying&&!p.playWhenReady&&p.playerError==null&&p.currentPosition<1500L)
                    trace("Próxima faixa pausada")
                if(!p.playWhenReady&&p.hasNextMediaItem()&&atTail()&&p.playerError==null)
                    trace("Fim da faixa · próxima na fila")
                if(atCompletionBoundary()){
                    if(endedAttempt==(item to index)||continuationJob?.isActive==true)return
                    val action=nextAction(automatic)
                    if(action==NeroCompletionAction.NONE){
                        trace(when{
                            blocked()->"Fim · reprodução impedida"
                            !completionIntent.requested(p.playWhenReady)->"Fim · intenção de reprodução pausada"
                            p.hasNextMediaItem()->"Fim · próxima faixa pendente"
                            !NeroAutoplay.enabled(applicationContext)->"Fim da fila · Autoplay desativado"
                            !radioAllowed()->"Fim da fila · extensão indisponível"
                            else->"Fim da fila"
                        })
                        return
                    }
                    endedAttempt=item to index
                    continuationJob=timerScope.launch{
                        // Decide from the final event snapshot, not the individual
                        // callback order, and recheck after all events settle.
                        delay(10L)
                        fun valid()=p.currentMediaItem==item&&p.currentMediaItemIndex==index&&
                            atCompletionBoundary()&&completionIntent.requested(p.playWhenReady)&&!blocked()
                        if(!valid())return@launch
                        if(p.hasNextMediaItem()){
                            continuationJob=null
                            trace("Avançando para a próxima faixa")
                            p.seekToNextMediaItem()
                            if(p.currentMediaItemIndex!=index&&!blocked()){
                                // If a seek leaves an ended or idle engine, rebuild
                                // the current source before asserting play intent.
                                if(p.playbackState==Player.STATE_ENDED)p.stop()
                                if(p.playbackState==Player.STATE_IDLE)p.prepare()
                                p.play()
                            }else trace("Próxima faixa não selecionada ou impedida")
                            return@launch
                        }
                        if(!radioAllowed()){trace("Fim da fila · extensão indisponível");return@launch}
                        val seed=youtubeRefFromItem(item)?.let(::musicHitFromRef)
                        if(seed==null){trace("Fim da fila · sem faixa online para recomendação");return@launch}
                        if(!NeroSupabase.identityReady.value){trace("Fim da fila · conta carregando");return@launch}
                        val owner=NeroSupabase.activeUid.value
                        val selectedGenre=item.playbackOrigin()?.takeIf{it.kind=="search"}?.name
                        val profile=neroContinuity(seed,selectedGenre)
                        if(profile.genres.isEmpty()){trace("Fim da fila · gênero não identificado");return@launch}
                        val ids=(0 until p.mediaItemCount).map{p.getMediaItemAt(it).mediaId}
                        val hidden=runCatching{scopedHiddenSongs(applicationContext,owner)}.getOrElse{
                            trace("Fim da fila · preferências indisponíveis");return@launch
                        }
                        val excluded=(ids+history(applicationContext).map{it.id}+hidden).map{it.removePrefix("youtube:")}.toSet()
                        trace("Procurando próximas faixas")
                        try{
                            val rows=onlineRadio(seed,excluded,selectedGenre).take(10)
                            if(!valid()||!radioAllowed()||!NeroSupabase.identityReady.value||
                                NeroSupabase.activeUid.value!=owner||
                                (0 until p.mediaItemCount).map{p.getMediaItemAt(it).mediaId}!=ids)return@launch
                            val hiddenNow=runCatching{scopedHiddenSongs(applicationContext,owner)}.getOrElse{
                                trace("Fim da fila · preferências indisponíveis");return@launch
                            }
                            val next=rows.filter{it.id !in hiddenNow&&profile.accepts(it)}
                            if(next.isEmpty()){trace("Fim da fila · sem sugestões compatíveis");return@launch}
                            val items=next.map{it.queueItem()}.let{queue->
                                profile.genreLabel?.let{queue.withOrigin(PlaybackOrigin("search",it,""))}?:queue
                            }
                            continuationJob=null
                            p.stop()
                            p.setMediaItems(listOf(item)+items,1,0L)
                            p.prepare()
                            p.play()
                        }catch(e:CancellationException){throw e}
                        catch(_:Exception){trace("Fim da fila · recomendações indisponíveis")}
                    }
                    return
                }
                // A native transition may select the next item yet leave it
                // paused. Resume only a documented internal end pause, never
                // after an explicit pause, loss of focus or a timer expiration.
                if(!automatic||nextAction(true)!=NeroCompletionAction.START_CURRENT)return
                if(continuationJob?.isActive==true)return
                trace("Preparando próxima faixa")
                continuationJob=timerScope.launch{
                    delay(10L)
                    if(p.currentMediaItem!=item||p.currentMediaItemIndex!=index||
                        nextAction(true)!=NeroCompletionAction.START_CURRENT)return@launch
                    continuationJob=null
                    if(p.playbackState==Player.STATE_IDLE)p.prepare()
                    p.play()
                }
            }
        })
        timerScope.launch {
            NeroSleepTimer.deadline.collectLatest { deadline ->
                if(deadline!=null){
                    delay((deadline-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                    if(NeroSleepTimer.deadline.value==deadline){
                        completionIntent.cancel()
                        cancelContinuation()
                        endedAttempt=null
                        player.pause()
                        NeroSleepTimer.cancel()
                    }
                }
            }
        }
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        session = MediaLibrarySession.Builder(this, player, NeroCarLibrary(applicationContext,timerScope){command->
            if(command==Player.COMMAND_PLAY_PAUSE||command==Player.COMMAND_STOP){
                completionIntent.cancel()
                cancelContinuation()
                endedAttempt=null
            }
        }).setSessionActivity(activity).build()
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
                    NeroPlaybackAccess.update(null,false)
                    applyPlaybackPolicy()
                    if(ready&&uid!=null){
                        while(true){
                            val verified=verifiedPremium(applicationContext,uid)
                            if(!NeroSupabase.identityReady.value||NeroSupabase.activeUid.value!=uid)break
                            NeroPlaybackAccess.update(uid,verified)
                            applyPlaybackPolicy()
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
