package br.com.timachado.neromusic
import androidx.media3.common.Player
import org.junit.Assert.*
import org.junit.Test
class NeroPlaybackControlsTest{
    @Test fun naturalEndAdvancesExistingQueueEvenIfMedia3PausesBetweenCallbacks(){
        val intent=NeroCompletionIntent()
        intent.intent(true,Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertEquals(NeroCompletionAction.ADVANCE_QUEUE,neroCompletionAction(
            intent.requested(true),false,intent.endPause,Player.STATE_ENDED,true,true,false))
        intent.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        repeat(3){
            // The same decision is still valid after a separate event batch.
            assertEquals(NeroCompletionAction.ADVANCE_QUEUE,neroCompletionAction(
                intent.requested(false),false,intent.endPause,Player.STATE_ENDED,true,true,false))
        }
        intent.transition(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        assertEquals(NeroCompletionAction.START_CURRENT,neroCompletionAction(
            intent.requested(false),true,intent.endPause,Player.STATE_READY,false,true,false))
        intent.intent(true,Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertEquals(NeroCompletionAction.NONE,neroCompletionAction(
            intent.requested(true),true,intent.endPause,Player.STATE_READY,false,true,false))
    }
    @Test fun endPauseAtTheOldTrackBoundaryAdvancesWithoutWaitingForEnded(){
        assertTrue(neroAtAudioTail(179900L,180000L))
        assertFalse(neroAtAudioTail(100L,180000L))
        assertFalse(neroAtAudioTail(0L,150L))
        assertFalse(neroAtAudioTail(1000L,-1L))
        val intent=NeroCompletionIntent()
        intent.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        assertEquals(NeroCompletionAction.ADVANCE_QUEUE,neroCompletionAction(
            intent.requested(false),false,intent.endPause,Player.STATE_READY,true,true,false,true))
        assertEquals(NeroCompletionAction.NONE,neroCompletionAction(
            intent.requested(false),false,intent.endPause,Player.STATE_READY,true,true,false,false))
        intent.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertEquals(NeroCompletionAction.NONE,neroCompletionAction(
            intent.requested(false),false,intent.endPause,Player.STATE_READY,true,true,false,true))
    }
    @Test fun lastQueueItemUsesRadioOnlyWhenEnabledAndDoesNotReplayFinalItem(){
        val intent=NeroCompletionIntent()
        intent.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        assertEquals(NeroCompletionAction.EXTEND_RADIO,neroCompletionAction(
            intent.requested(false),false,intent.endPause,Player.STATE_ENDED,false,true,false))
        assertEquals(NeroCompletionAction.NONE,neroCompletionAction(
            intent.requested(false),false,intent.endPause,Player.STATE_ENDED,false,false,false))
    }
    @Test fun naturalEndNeverOverridesIntentionalPauseFocusLossOrTimer(){
        for(reason in listOf(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
            Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)){
            val intent=NeroCompletionIntent()
            intent.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
            intent.intent(false,reason)
            assertEquals(NeroCompletionAction.NONE,neroCompletionAction(
                intent.requested(false),true,intent.endPause,Player.STATE_ENDED,true,true,false))
        }
        assertEquals(NeroCompletionAction.NONE,neroCompletionAction(
            true,false,true,Player.STATE_ENDED,true,true,true))
        val intent=NeroCompletionIntent()
        intent.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        intent.transition(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        assertFalse(intent.requested(false))
        intent.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        intent.cancel()
        assertFalse(intent.requested(false))
    }
    private fun handoff(automatic:Boolean=true,endPause:Boolean=false,requested:Boolean=true,
        state:Int=Player.STATE_READY,next:Boolean=false,error:Boolean=false,suppressed:Boolean=false,
        video:Boolean=false,follower:Boolean=false,expired:Boolean=false)=neroHandoffAction(
            automatic,endPause,requested,state,next,error,suppressed,video,follower,expired)

    @Test fun automaticHandoffKeepsPlaybackButDoesNotOverridePauses(){
        assertEquals(NeroHandoffAction.NONE,handoff())
        assertEquals(NeroHandoffAction.START_CURRENT,handoff(endPause=true,requested=false))
        assertEquals(NeroHandoffAction.START_CURRENT,handoff(state=Player.STATE_IDLE))
        assertEquals(NeroHandoffAction.ADVANCE_QUEUE,handoff(state=Player.STATE_ENDED,next=true))
        assertEquals(NeroHandoffAction.NONE,handoff(state=Player.STATE_ENDED))
        assertEquals(NeroHandoffAction.NONE,handoff(requested=false))
        assertEquals(NeroHandoffAction.NONE,handoff(automatic=false))
        assertEquals(NeroHandoffAction.NONE,handoff(endPause=true,requested=false,error=true))
        assertEquals(NeroHandoffAction.NONE,handoff(endPause=true,requested=false,suppressed=true))
        assertEquals(NeroHandoffAction.NONE,handoff(endPause=true,requested=false,video=true))
        assertEquals(NeroHandoffAction.NONE,handoff(endPause=true,requested=false,follower=true))
        assertEquals(NeroHandoffAction.NONE,handoff(endPause=true,requested=false,expired=true))
    }
    @Test fun endOfItemPauseAndTransitionCanArriveInEitherOrder(){
        val events=NeroHandoffEvents()
        events.transition(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        events.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        assertEquals(true to true,events.consume())
        events.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        events.transition(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        assertEquals(true to true,events.consume())
        assertEquals(false to false,events.consume())
    }
    @Test fun explicitPauseFocusLossAndReplacementInvalidatePendingHandoff(){
        val events=NeroHandoffEvents()
        for(reason in listOf(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)){
            events.transition(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            events.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
            events.intent(false,reason)
            assertEquals(false to false,events.consume())
        }
        events.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        events.transition(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        assertEquals(false to false,events.consume())
    }
    @Test fun queuedContinuationRespectsPauseAndOwnership(){
        assertTrue(neroContinueQueuedAudio(true,true,false,false,false))
        assertFalse(neroContinueQueuedAudio(false,true,false,false,false))
        assertFalse(neroContinueQueuedAudio(true,false,false,false,false))
        assertFalse(neroContinueQueuedAudio(true,true,true,false,false))
        assertFalse(neroContinueQueuedAudio(true,true,false,true,false))
        assertFalse(neroContinueQueuedAudio(true,true,false,false,true))
    }
    @Test fun queueStepPreservesThePriorPlayIntent(){
        for(requested in listOf(true,false)){
            val calls=mutableListOf<String>()
            val player=java.lang.reflect.Proxy.newProxyInstance(Player::class.java.classLoader,arrayOf(Player::class.java)){_,method,_->
                when(method.name){
                    "isCommandAvailable","hasNextMediaItem"->true
                    "getPlaybackState"->Player.STATE_IDLE
                    "getPlayWhenReady"->requested
                    "seekToNextMediaItem","prepare","play"->{calls.add(method.name);null}
                    else->throw AssertionError("Unexpected player call: "+method.name)
                }
            } as Player
            neroQueueStep(player,true)
            assertEquals(if(requested)listOf("seekToNextMediaItem","prepare","play")else listOf("seekToNextMediaItem"),calls)
        }
    }
    @Test fun genericFailureIncludesDiagnosticCode(){
        assertTrue(neroPlaybackErrorMessage(4001).contains("Media3 4001"))
    }
    @Test fun bufferingCanBePaused(){
        assertEquals(NeroPlaybackAction.PAUSE,neroPlaybackAction(true,Player.STATE_BUFFERING))
        assertEquals(NeroPlaybackAction.RESUME,neroPlaybackAction(false,Player.STATE_BUFFERING))
    }
    @Test fun failedPlaybackPreparesAgainAndEndedRestarts(){
        assertEquals(NeroPlaybackAction.PREPARE,neroPlaybackAction(true,Player.STATE_IDLE))
        assertEquals(NeroPlaybackAction.RESTART,neroPlaybackAction(true,Player.STATE_ENDED))
        assertFalse(neroPlayRequested(true,Player.STATE_IDLE))
        assertFalse(neroPlayRequested(true,Player.STATE_ENDED))
    }
    @Test fun readyControlsMatchPlaybackIntent(){
        assertEquals(NeroPlaybackAction.PAUSE,neroPlaybackAction(true,Player.STATE_READY))
        assertEquals(NeroPlaybackAction.RESUME,neroPlaybackAction(false,Player.STATE_READY))
    }
    @Test fun relativeSeekUsesTenSecondsAndClampsToTrack(){
        assertEquals(20000L,neroTenSecondTarget(30000L,120000L,false))
        assertEquals(40000L,neroTenSecondTarget(30000L,120000L,true))
        assertEquals(0L,neroTenSecondTarget(3000L,120000L,false))
        assertEquals(120000L,neroTenSecondTarget(115000L,120000L,true))
        assertEquals(120000L,neroTenSecondTarget(130000L,120000L,true))
        assertNull(neroTenSecondTarget(1000L,0L,true))
        assertNull(neroTenSecondTarget(-1L,10000L,false))
    }
    @Test fun videoRetryNeverTargetsAnotherTrackOrQuality(){
        assertTrue(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",true,0,0,Player.STATE_BUFFERING))
        assertTrue(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",true,360,360,Player.STATE_IDLE))
        assertFalse(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijl",true,0,0,Player.STATE_BUFFERING))
        assertFalse(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",false,0,0,Player.STATE_BUFFERING))
        assertFalse(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",true,360,720,Player.STATE_BUFFERING))
        assertFalse(neroVideoRetryAllowed("youtube:abcdefghijk","youtube:abcdefghijk",true,0,0,Player.STATE_READY))
    }
}
