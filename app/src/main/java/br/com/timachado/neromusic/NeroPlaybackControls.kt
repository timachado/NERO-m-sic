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
internal fun neroPlaybackErrorMessage(code:Int):String=(when(code){
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT->"Conexão indisponível ou instável. Confira sua internet e toque em Play para tentar novamente."
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS->"A fonte da faixa não respondeu como esperado. Toque em Play para tentar novamente."
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND->"Arquivo indisponível. Confira se a faixa ainda está no aparelho ou na fonte musical."
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION->"Sem permissão para acessar esta faixa. Confira as permissões de áudio do aplicativo."
    else->"Falha na reprodução. Toque em Play para tentar novamente."
})+" · Media3 "+code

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
    private var used=false
    fun select(next:NeroAudioSelection?){
        if(selection!=next){selection=next;used=false}
    }
    fun recovered(current:NeroAudioSelection){if(selection==current)used=false}
    fun tryUse(next:NeroAudioSelection,code:Int,http:Int?,io:Boolean,security:Boolean,playRequested:Boolean):Boolean{
        select(next)
        if(used||!playRequested||!neroAudioLoadRetryable(code,http,io,security))return false
        used=true
        return true
    }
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
    hasNext:Boolean,hasError:Boolean,suppressed:Boolean,video:Boolean,follower:Boolean,timerExpired:Boolean):NeroHandoffAction {
    if((!automatic&&!endPause)||(!requested&&!endPause)||hasError||suppressed||
        video||follower||timerExpired)return NeroHandoffAction.NONE
    if(state==Player.STATE_ENDED)
        return if(hasNext)NeroHandoffAction.ADVANCE_QUEUE else NeroHandoffAction.NONE
    if(state==Player.STATE_IDLE||!requested)return NeroHandoffAction.START_CURRENT
    return NeroHandoffAction.NONE
}

// An explicit or system pause invalidates the one-shot native handoff, even
// when callbacks for an automatic transition arrived in the same event batch.
internal class NeroHandoffEvents {
    private var automatic=false
    private var endPause=false
    fun transition(reason:Int){
        if(reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)automatic=true
        else cancel()
    }
    fun intent(requested:Boolean,reason:Int){
        if(requested)endPause=false
        else if(reason==Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)endPause=true
        else cancel()
    }
    fun cancel(){automatic=false;endPause=false}
    fun consume():Pair<Boolean,Boolean> = (automatic to endPause).also{cancel()}
}

// Non-sensitive, in-memory status for the affected queue item, visible in
// the normal player without requiring ADB or collecting listening history.
internal object NeroQueueTrace {
    data class Status(val mediaId:String,val pauseReason:Int?,val state:Int,val suppression:Int,
        val detail:String,val count:Int,val next:Boolean){
        val message:String get()=detail+" · fila "+count+" · próxima "+(if(next)"sim" else "não")+
            " · estado "+state+" · pausa "+(pauseReason?.toString()?:"—")+" · foco "+suppression
    }
    private val mutable=kotlinx.coroutines.flow.MutableStateFlow<Status?>(null)
    val status: kotlinx.coroutines.flow.StateFlow<Status?> = mutable
    fun clear(){mutable.value=null}
    fun record(id:String,reason:Int?,state:Int,suppression:Int,detail:String,count:Int,next:Boolean){
        mutable.value=Status(id,reason,state,suppression,detail,count,next)
    }
}

// Persist the player's internal end pause across onEvents batches. A genuine
// pause, focus loss, remote stop or replacement invalidates that intent.
internal class NeroCompletionIntent {
    var endPause=false
        private set
    fun intent(requested:Boolean,reason:Int){
        endPause=!requested&&reason==Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
    }
    fun transition(reason:Int){
        if(reason!=Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)endPause=false
    }
    fun requested(actual:Boolean)=actual||endPause
    fun cancel(){endPause=false}
}
internal enum class NeroCompletionAction { NONE, ADVANCE_QUEUE, EXTEND_RADIO, START_CURRENT }
internal fun neroCompletionAction(requested:Boolean,automatic:Boolean,endPause:Boolean,state:Int,
    next:Boolean,radio:Boolean,blocked:Boolean,atTail:Boolean=false):NeroCompletionAction {
    if(!requested||blocked)return NeroCompletionAction.NONE
    // Some end-of-item pauses are published while the old item is still READY.
    // Advance only on Media3's own end reason plus a measured track boundary.
    if(endPause&&next&&atTail)return NeroCompletionAction.ADVANCE_QUEUE
    if(state==Player.STATE_ENDED)return when {
        next->NeroCompletionAction.ADVANCE_QUEUE
        radio->NeroCompletionAction.EXTEND_RADIO
        else->NeroCompletionAction.NONE
    }
    return if(automatic&&(endPause||state==Player.STATE_IDLE))NeroCompletionAction.START_CURRENT
        else NeroCompletionAction.NONE
}

internal fun neroAtAudioTail(position:Long,duration:Long):Boolean =
    duration>0L&&position>0L&&position>=duration-minOf(250L,duration/20L)
