package br.com.timachado.neromusic
import androidx.media3.common.Player
import org.junit.Assert.*
import org.junit.Test
class NeroPlaybackControlsTest{
    private fun handoff(automatic:Boolean=true,endPause:Boolean=false,requested:Boolean=true,
        state:Int=Player.STATE_READY,next:Boolean=false,error:Boolean=false,suppressed:Boolean=false,
        video:Boolean=false,follower:Boolean=false,expired:Boolean=false,carriedIntent:Boolean=false)=neroHandoffAction(
            automatic,endPause,requested,state,next,error,suppressed,video,follower,expired,carriedIntent)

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
    private val oldTarget=NeroHandoffTarget("local:first",0)
    private val newTarget=NeroHandoffTarget("local:second",1)
    @Test fun delayedAutomaticPauseRetainsIntentAcrossEventBatches(){
        val events=NeroHandoffEvents()
        events.intent(true,Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,oldTarget,100L)
        events.transition(newTarget,Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,true,200L)
        val ticket=events.current(201L)!!
        // The first callback still reports READY and the previous run request.
        assertEquals(NeroHandoffAction.NONE,handoff())
        // A later snapshot is stopped even though no external pause was received.
        assertEquals(ticket.serial,events.current(900L)!!.serial)
        assertEquals(NeroHandoffAction.START_CURRENT,handoff(requested=false,carriedIntent=true))
        assertTrue(events.claim(ticket.serial))
        assertFalse(events.claim(ticket.serial))
        events.finish(ticket.serial)
        assertNull(events.current(1000L))
    }
    @Test fun endOfItemPauseAndTransitionCanArriveInEitherOrder(){
        for(pauseFirst in listOf(false,true)){
            val events=NeroHandoffEvents()
            events.intent(true,Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,oldTarget,100L)
            if(pauseFirst)events.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM,oldTarget,200L)
            events.transition(newTarget,Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,!pauseFirst,201L)
            if(!pauseFirst)events.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM,newTarget,202L)
            val ticket=events.current(203L)!!
            assertEquals(newTarget,ticket.target)
            assertEquals(NeroHandoffAction.START_CURRENT,handoff(automatic=ticket.automatic,endPause=ticket.endPause,requested=false,carriedIntent=true))
        }
    }
    @Test fun explicitPauseFocusLossAndReplacementInvalidatePendingHandoff(){
        for(reason in listOf(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)){
            val events=NeroHandoffEvents()
            events.intent(true,Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,oldTarget,100L)
            events.transition(newTarget,Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,true,200L)
            val ticket=events.current(201L)!!
            events.intent(false,reason,newTarget,202L)
            assertNull(events.current(203L))
            assertFalse(events.claim(ticket.serial))
            // Late AUTO notification must not undo an explicit pause.
            events.transition(newTarget,Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,false,204L)
            assertNull(events.current(205L))
        }
        val events=NeroHandoffEvents()
        events.intent(true,Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,oldTarget,100L)
        events.intent(false,Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM,oldTarget,200L)
        events.transition(newTarget,Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,false,201L)
        assertNull(events.current(202L))
    }
    @Test fun duplicateCallbacksDoNotRearmAndExpiredTicketCannotRestart(){
        val events=NeroHandoffEvents()
        events.intent(true,Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,oldTarget,100L)
        events.transition(newTarget,Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,true,200L)
        val first=events.current(201L)!!
        assertTrue(events.claim(first.serial))
        events.transition(newTarget,Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,true,300L)
        assertEquals(first.serial,events.current(301L)!!.serial)
        assertFalse(events.claim(first.serial))
        assertNull(events.current(12200L))
        assertFalse(events.claim(first.serial))
    }
    @Test fun aReadyCallbackDoesNotConfirmPlaybackWithoutForwardProgress(){
        val progress=NeroHandoffProgress()
        assertFalse(progress.confirmed(true,120000L,100L))
        assertFalse(progress.confirmed(true,120000L,1000L))
        assertFalse(progress.confirmed(false,0L,1100L))
        assertFalse(progress.confirmed(true,0L,1200L))
        assertFalse(progress.confirmed(true,300L,1500L))
        assertTrue(progress.confirmed(true,800L,2000L))
    }
    @Test fun carriedIntentNeverOverridesErrorSuppressionTimerOrAnUnrelatedItem(){
        assertEquals(NeroHandoffAction.NONE,handoff(requested=false,carriedIntent=true,error=true))
        assertEquals(NeroHandoffAction.NONE,handoff(requested=false,carriedIntent=true,suppressed=true))
        assertEquals(NeroHandoffAction.NONE,handoff(requested=false,carriedIntent=true,expired=true))
        assertEquals(NeroHandoffAction.NONE,handoff(automatic=false,requested=false,carriedIntent=true))
        assertEquals(NeroHandoffAction.NONE,handoff(state=Player.STATE_ENDED,requested=false,carriedIntent=true,next=false))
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
