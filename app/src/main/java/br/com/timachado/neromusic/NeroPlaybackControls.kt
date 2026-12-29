package br.com.timachado.neromusic

import androidx.media3.common.Player
import androidx.media3.common.PlaybackException

internal fun neroPlayRequested(playWhenReady:Boolean,state:Int):Boolean =
    playWhenReady && (state==Player.STATE_BUFFERING||state==Player.STATE_READY)

internal enum class NeroPlaybackAction{PAUSE,RESUME,PREPARE,RESTART}
internal fun neroPlaybackAction(playWhenReady:Boolean,state:Int):NeroPlaybackAction=when{
    neroPlayRequested(playWhenReady,state)->NeroPlaybackAction.PAUSE
    state==Player.STATE_IDLE->NeroPlaybackAction.PREPARE
    state==Player.STATE_ENDED->NeroPlaybackAction.RESTART
    else->NeroPlaybackAction.RESUME
}

// Respect actual available commands. No automatic playback retries or queue replacement.
internal fun toggleNeroPlayback(player:Player){
    if(!player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)||player.currentMediaItem==null)return
    when(neroPlaybackAction(player.playWhenReady,player.playbackState)){
        NeroPlaybackAction.PAUSE->player.pause()
        NeroPlaybackAction.PREPARE->{
            if(!player.isCommandAvailable(Player.COMMAND_PREPARE))return
            player.prepare();player.play()
        }
        NeroPlaybackAction.RESTART->{
            if(!player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))return
            player.seekTo(0L);player.play()
        }
        NeroPlaybackAction.RESUME->player.play()
    }
}
internal fun neroPlaybackErrorText(code:Int):String=when(code){
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT->"Conexão indisponível ou instável. Confira sua internet e toque em Play para tentar novamente."
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS->"A fonte da faixa não respondeu como esperado. Toque em Play para tentar novamente."
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND->"Arquivo indisponível. Confira se a faixa ainda está no aparelho ou na fonte musical."
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION->"Sem permissão para acessar esta faixa. Confira as permissões de áudio do aplicativo."
    else->"Falha na reprodução. Toque em Play para tentar novamente."
}
internal fun neroPlaybackErrorMessage(code:Int):String=neroPlaybackErrorText(code)+" · Media3 "+code

// A retry is explicit, preserves the timeline and position and never starts a
// different item after the original error has already cleared.
internal fun retryNeroPlayback(player:Player){
    if(player.playerError==null||player.playbackState!=Player.STATE_IDLE||player.currentMediaItem==null)return
    if(!player.isCommandAvailable(Player.COMMAND_PREPARE)||!player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))return
    player.prepare()
    player.play()
}

// Relative seek in the current item only, using the controller's live position.
internal fun neroTenSecondTarget(position:Long,duration:Long,forward:Boolean):Long?{
    if(duration<=0L||position<0L)return null
    val current=position.coerceAtMost(duration)
    return if(forward)current+minOf(10000L,duration-current) else (current-10000L).coerceAtLeast(0L)
}
internal fun canNeroSeekTenSeconds(player:Player?,expectedId:String):Boolean =
    player!=null&&expectedId.isNotBlank()&&NeroPlaybackAccess.allowed()&&
    player.isCommandAvailable(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)&&
    player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)&&
    player.currentMediaItem?.mediaId==expectedId&&player.isCurrentMediaItemSeekable&&
    player.duration>0L&&!TogetherFollowerPlayback.ownsCurrentMedia(expectedId)
internal fun neroSeekTenSeconds(player:Player?,expectedId:String,forward:Boolean){
    if(player==null||!canNeroSeekTenSeconds(player,expectedId))return
    val target=neroTenSecondTarget(player.currentPosition,player.duration,forward)?:return
    if(canNeroSeekTenSeconds(player,expectedId)&&target!=player.currentPosition)player.seekTo(target)
}

// An explicit retry of a stalled video; never change the selected item or queue.
internal fun neroVideoRetryAllowed(expectedId:String,currentId:String?,isVideo:Boolean,expectedQuality:Int,currentQuality:Int,state:Int):Boolean =
    expectedId.isNotBlank()&&expectedId==currentId&&isVideo&&expectedQuality==currentQuality&&state in setOf(Player.STATE_BUFFERING,Player.STATE_IDLE)
internal fun retryNeroVideo(player:Player,expectedId:String,quality:Int){
    val item=player.currentMediaItem?:return
    if(!neroVideoRetryAllowed(expectedId,item.mediaId,item.isNeroVideo(),quality,item.videoQuality(),player.playbackState)||TogetherFollowerPlayback.ownsCurrentMedia(expectedId))return
    if(!player.isCommandAvailable(Player.COMMAND_PREPARE)||!player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))return
    if(player.playbackState==Player.STATE_BUFFERING){
        if(!player.isCommandAvailable(Player.COMMAND_STOP))return
        player.stop()
    }
    if(player.currentMediaItem?.mediaId!=expectedId||player.currentMediaItem?.isNeroVideo()!=true||player.currentMediaItem?.videoQuality()!=quality)return
    player.prepare();player.play()
}

// Selecting Video explicitly starts the same track; quality changes and returning to audio preserve playback intent.
internal fun neroVideoSwitchShouldPlay(wasVideo:Boolean,targetVideo:Boolean,wasPlaying:Boolean):Boolean =
    wasPlaying||(!wasVideo&&targetVideo)

// A failed video has no reliable playback duration or progress. Returning to
// audio uses the position and intent saved before entering video mode.
internal fun neroVideoReturnPosition(videoPosition:Long,videoDuration:Long,previousAudioPosition:Long?,failed:Boolean):Long =
    if(failed||videoDuration<=0L)(previousAudioPosition?:videoPosition).coerceAtLeast(0L)
    else videoPosition.coerceIn(0L,videoDuration)

internal fun neroVideoReturnShouldPlay(videoRequested:Boolean,failed:Boolean,previousAudioRequested:Boolean):Boolean =
    videoRequested||(failed&&previousAudioRequested)



// Recover the already requested online audio selection once. Permanent access
// denial, unavailable files and decoder failures are not retried automatically.
internal fun neroAudioLoadRetryable(code:Int,http:Int?,io:Boolean,security:Boolean):Boolean{
    if(security)return false
    if(http!=null)return http==408||http in 500..599
    return when(code){
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT->true
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED->io
        else->false
    }
}
internal data class NeroAudioSelection(val mediaId:String,val index:Int)
internal class NeroAudioRetryBudget{
    private var selection:NeroAudioSelection?=null
    private var used=0
    fun select(next:NeroAudioSelection?){
        if(selection!=next){selection=next;used=0}
    }
    fun recovered(current:NeroAudioSelection){if(selection==current)used=0}
    fun tryUse(next:NeroAudioSelection,code:Int,http:Int?,io:Boolean,security:Boolean,playRequested:Boolean,midTrack:Boolean=false):Boolean{
        select(next)
        // Extend the budget only after actual playback and for a documented
        // transient transport error. Source resolution and other errors stay
        // on the previous one-attempt budget; denied sources stay at zero.
        val limit=if(midTrack&&neroTransientTransport(code,http))2 else 1
        if(used>=limit||!playRequested||!neroAudioLoadRetryable(code,http,io,security))return false
        used++
        return true
    }
    fun retryDelayMs():Long=if(used>1)1800L else 650L
}

internal fun neroQueueStep(player:Player,forward:Boolean){
    val command=if(forward)Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM else Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
    if(!player.isCommandAvailable(command))return
    if(if(forward)!player.hasNextMediaItem() else !player.hasPreviousMediaItem())return
    val idle=player.playbackState==Player.STATE_IDLE
    val requested=player.playWhenReady
    if(forward)player.seekToNextMediaItem() else player.seekToPreviousMediaItem()
    // Seeking an idle timeline alone never re-prepares a failed Media3 player.
    if(requested&&player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)){
        if(idle&&player.isCommandAvailable(Player.COMMAND_PREPARE))player.prepare()
        // The seek can reset playback intent on an idle/ended timeline.
        // Preserve the intent sampled before the explicit queue action.
        player.play()
    }
}

internal fun neroContinueQueuedAudio(requested:Boolean,hasNext:Boolean,video:Boolean,follower:Boolean,timerExpired:Boolean):Boolean =
    requested && hasNext && !video && !follower && !timerExpired

// Only a native automatic transition or Media3's explicit end-of-item pause
// can request a repair. Never treat an arbitrary stopped player as autoplay.
internal enum class NeroHandoffAction { NONE, START_CURRENT, ADVANCE_QUEUE }
internal fun neroHandoffAction(automatic:Boolean,endPause:Boolean,requested:Boolean,state:Int,
    hasNext:Boolean,hasError:Boolean,suppressed:Boolean,video:Boolean,follower:Boolean,timerExpired:Boolean,
    carriedIntent:Boolean=false):NeroHandoffAction {
    if((!automatic&&!endPause)||(!requested&&!endPause&&!carriedIntent)||hasError||suppressed||
        video||follower||timerExpired)return NeroHandoffAction.NONE
    if(state==Player.STATE_ENDED)
        return if(hasNext)NeroHandoffAction.ADVANCE_QUEUE else NeroHandoffAction.NONE
    if(state==Player.STATE_IDLE||!requested)return NeroHandoffAction.START_CURRENT
    return NeroHandoffAction.NONE
}

// Retain an already requested automatic transition across Media3 event batches.
// A ticket is bounded, selection-specific and can be repaired at most once.
// Explicit or system pauses revoke intent even when callbacks arrive out of order.
internal data class NeroHandoffTarget(val mediaId:String,val index:Int)
internal data class NeroHandoffTicket(val serial:Long,val target:NeroHandoffTarget,
    val deadline:Long,val automatic:Boolean,val endPause:Boolean)
internal class NeroHandoffEvents {
    private var wanted=false
    private var nextSerial=0L
    private var pending:NeroHandoffTicket?=null
    private var repaired=false
    private fun arm(target:NeroHandoffTarget,automatic:Boolean,endPause:Boolean,now:Long){
        val old=current(now)
        if(old!=null&&old.target==target){
            pending=old.copy(automatic=old.automatic||automatic,endPause=old.endPause||endPause)
        }else{
            pending=NeroHandoffTicket(++nextSerial,target,now+12000L,automatic,endPause)
            repaired=false
        }
    }
    fun transition(target:NeroHandoffTarget?,reason:Int,requested:Boolean,now:Long){
        if(reason!=Player.MEDIA_ITEM_TRANSITION_REASON_AUTO||target==null){cancel();return}
        if(!wanted&&!requested){cancel();return}
        wanted=true
        arm(target,true,false,now)
    }
    fun intent(requested:Boolean,reason:Int,target:NeroHandoffTarget?,now:Long){
        if(requested){wanted=true;return}
        if(reason==Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM&&wanted&&target!=null){
            arm(target,false,true,now)
        }else{
            wanted=false
            cancel()
        }
    }
    fun current(now:Long):NeroHandoffTicket?{
        if(pending?.let{now>=it.deadline}==true)cancel()
        return pending
    }
    fun claim(serial:Long):Boolean{
        if(pending?.serial!=serial||repaired)return false
        repaired=true
        return true
    }
    fun finish(serial:Long){if(pending?.serial==serial)cancel()}
    fun cancel(){pending=null;repaired=false}
}

// A READY/isPlaying callback alone does not prove that the next selection
// started; require actual forward progress across two or more observations.
internal class NeroHandoffProgress {
    private var since:Long?=null
    private var startPosition=0L
    private var lastPosition=0L
    fun confirmed(playing:Boolean,position:Long,now:Long):Boolean{
        if(!playing){since=null;return false}
        val previous=since
        if(previous==null||position<lastPosition){
            since=now;startPosition=position;lastPosition=position
            return false
        }
        lastPosition=position
        return now-previous>=750L&&position-startPosition>=500L
    }
}

// Non-sensitive, in-memory status for the affected queue item, visible in
// the normal player without requiring ADB or collecting listening history.
internal object NeroQueueTrace {
    data class Status(val mediaId:String,val pauseReason:Int?,val state:Int,val suppression:Int){
        val message:String get()="Transição automática · estado "+state+
            " · pausa "+(pauseReason?.toString()?:"—")+" · foco "+suppression
    }
    private val mutable=kotlinx.coroutines.flow.MutableStateFlow<Status?>(null)
    val status: kotlinx.coroutines.flow.StateFlow<Status?> = mutable
    fun clear(){mutable.value=null}
    fun record(id:String,reason:Int?,state:Int,suppression:Int){mutable.value=Status(id,reason,state,suppression)}
}
