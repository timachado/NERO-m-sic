package br.com.timachado.neromusic

import android.net.Uri
import androidx.media3.common.AdPlaybackState
import androidx.media3.common.AdViewProvider
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.ads.AdsLoader
import androidx.media3.exoplayer.source.ads.AdsMediaSource
import java.io.IOException

// Count real completions, and reserve a post-roll only for the currently playing
// track near its end. Preloaded sources cannot consume the cadence.
internal class NeroAudioSpotCadence {
    private var completed=0
    private var last:Long?=null
    fun reset(){completed=0;last=null}
    fun complete(){completed=(completed+1).coerceAtMost(3)}
    fun claim(now:Long):Boolean=reserve(now,0)
    fun claimForCurrentTrack(now:Long):Boolean=reserve(now,1)
    // Video may be a standalone clip. Its first natural ending can carry an ad;
    // subsequent video and audio slots share the same eight-minute cooldown.
    fun claimForCurrentVideo(now:Long):Boolean=reserve(now,3)
    private fun reserve(now:Long,currentCompletion:Int):Boolean{
        val previous=last
        if(completed+currentCompletion<(if(previous==null)2 else 3))return false
        if(previous!=null&&now-previous<480_000L)return false
        completed=0;last=now
        return true
    }
}

// Unknown status is intentionally ad-free rather than risking an ad for a
// paying listener. The lease belongs to the verified account only.
internal class NeroAudioSpotGate {
    val cadence=NeroAudioSpotCadence()
    private var owner:String?=null
    private var phase=NeroSubscriptionPhase.UNKNOWN
    private var until=0L
    private val observers=mutableSetOf<()->Unit>()
    fun reset(uid:String?){owner=uid;phase=NeroSubscriptionPhase.UNKNOWN;until=0L;cadence.reset();notifyChanged()}
    fun verify(uid:String?,status:NeroSubscriptionPhase,now:Long){
        if(owner!=uid)return
        phase=status;until=now+60_000L;notifyChanged()
    }
    fun allowed(uid:String?,ready:Boolean,premium:Boolean,now:Long):Boolean=
        ready&&uid==owner&&!premium&&now<until&&phase in setOf(NeroSubscriptionPhase.FREE,NeroSubscriptionPhase.EXPIRED,NeroSubscriptionPhase.REVOKED)
    fun add(observer:()->Unit){observers.add(observer)}
    fun remove(observer:()->Unit){observers.remove(observer)}
    fun tick(){notifyChanged()}
    private fun notifyChanged(){observers.toList().forEach{it()}}
}

// Post-roll on the same native player. Leave future sources undecided: Media3
// may preload them long before their actual selection. At the end of the
// real current item, either resolve the local ad or skip the group. A skipped
// or failed ad cannot hold the playlist. No separate player or pause/play call.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class NeroLocalSpotLoader(
    private val uri:Uri,
    private val gate:NeroAudioSpotGate,
    private val eligible:()->Boolean,
    private val clock:()->Long,
    private val video:Boolean=false
):AdsLoader {
    private var player:Player?=null
    private var listener:AdsLoader.EventListener?=null
    private var state:AdPlaybackState?=null
    private var id:Any?=null
    private var undecided=false
    private var pending=false
    private var started=false
    private var seenCurrent=false
    private fun publish(value:AdPlaybackState){state=value;listener?.onAdPlaybackState(value)}
    private fun skip(){
        if(!pending&&!undecided)return
        undecided=false;pending=false
        state?.let{publish(it.withSkippedAdGroup(0))}
    }
    private fun current(p:Player):Boolean{
        val timeline=p.currentTimeline
        val index=p.currentPeriodIndex
        return id!=null&&index>=0&&index<timeline.periodCount&&timeline.getPeriod(index,Timeline.Period()).adsId==id
    }
    private fun evaluate(){
        val p=player?:return
        if(!current(p)){
            // A source that was actually selected and then abandoned must not
            // leave an unavailable post-roll when the user skips / changes queue.
            if(seenCurrent&&!started)skip()
            return
        }
        seenCurrent=true
        if(pending){
            if(p.isPlayingAd)started=true
            if(!started&&!eligible())skip()
            return
        }
        if(!undecided||!p.playWhenReady)return
        val duration=p.contentDuration
        if(duration==C.TIME_UNSET){
            if(p.playbackState==Player.STATE_READY)skip()
            return
        }
        if(duration<30_000L){skip();return}
        if(duration-p.contentPosition>15_000L)return
        // Only the actual current track can claim the slot. Its natural
        // completion is the post-roll boundary; future prefetched items
        // do not consume the counter.
        undecided=false
        pending=eligible()&&p.contentPosition>=15_000L&&p.playerError==null&&
            p.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE&&
            (if(video)gate.cadence.claimForCurrentVideo(clock()) else gate.cadence.claimForCurrentTrack(clock()))
        if(pending)state?.let{publish(it.withAvailableAdUri(0,0,uri).withAdDurationsUs(arrayOf(longArrayOf(if(video)12_467_000L else 12_434_000L))))}
        else state?.let{publish(it.withSkippedAdGroup(0))}
    }
    private val checkGate:()->Unit={evaluate()}
    private val playbackListener=object:Player.Listener{
        override fun onEvents(player:Player,events:Player.Events){evaluate()}
        override fun onPositionDiscontinuity(old:Player.PositionInfo,new:Player.PositionInfo,reason:Int){
            if(pending&&started&&old.adGroupIndex!=C.INDEX_UNSET&&
                (new.adGroupIndex==C.INDEX_UNSET||old.mediaItemIndex!=new.mediaItemIndex)){
                pending=false;started=false
                state?.let{publish(it.withPlayedAd(0,0))}
            }
        }
    }
    override fun setPlayer(player:Player?){
        this.player?.removeListener(playbackListener)
        this.player=player
        if(listener!=null)player?.addListener(playbackListener)
    }
    override fun setSupportedContentTypes(vararg contentTypes:Int){}
    override fun start(adsMediaSource:AdsMediaSource,adTagDataSpec:DataSpec,adsId:Any,adViewProvider:AdViewProvider,eventListener:AdsLoader.EventListener){
        listener=eventListener;id=adsId
        player?.addListener(playbackListener)
        gate.add(checkGate)
        val existing=state
        if(existing!=null){eventListener.onAdPlaybackState(existing);evaluate();return}
        undecided=true
        publish(AdPlaybackState(adsId,C.TIME_END_OF_SOURCE).withAdCount(0,1))
        evaluate()
    }
    override fun stop(adsMediaSource:AdsMediaSource,eventListener:AdsLoader.EventListener){
        if(listener!==eventListener)return
        listener=null
        gate.remove(checkGate)
        player?.removeListener(playbackListener)
        // If Media3 releases a source before it ever plays, keep its
        // undecided state for later re-prepare. Never replay a used spot.
        if(seenCurrent)skip()
    }
    override fun handlePrepareComplete(adsMediaSource:AdsMediaSource,adGroupIndex:Int,adIndexInAdGroup:Int){}
    override fun handlePrepareError(adsMediaSource:AdsMediaSource,adGroupIndex:Int,adIndexInAdGroup:Int,exception:IOException){
        if(!pending&&!undecided)return
        pending=false;undecided=false
        state?.let{publish(it.withAdLoadError(adGroupIndex,adIndexInAdGroup))}
    }
    override fun release(){
        gate.remove(checkGate);player?.removeListener(playbackListener);player=null;listener=null;pending=false;undecided=false
    }
}
