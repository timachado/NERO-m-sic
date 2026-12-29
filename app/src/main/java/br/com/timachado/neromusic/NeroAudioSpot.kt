package br.com.timachado.neromusic

import android.net.Uri
import androidx.media3.common.AdPlaybackState
import androidx.media3.common.AdViewProvider
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.ads.AdsLoader
import androidx.media3.exoplayer.source.ads.AdsMediaSource
import java.io.IOException

// Only natural, long-enough audio completions count. A failed/preloaded ad
// consumes its slot so that retrying content cannot trigger an ad loop.
internal class NeroAudioSpotCadence {
    private var completed=0
    private var last:Long?=null
    fun reset(){completed=0;last=null}
    fun complete(){completed=(completed+1).coerceAtMost(3)}
    fun claim(now:Long):Boolean{
        val previous=last
        if(completed<(if(previous==null)2 else 3))return false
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
    private fun notifyChanged(){observers.toList().forEach{it()}}
}

// A single packaged spoken spot, no remote ad request, no second audio
// player, never call pause/play to insert or finish the spot.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class NeroLocalSpotLoader(
    private val uri:Uri,
    private val mediaId:String,
    private val gate:NeroAudioSpotGate,
    private val eligible:()->Boolean,
    private val clock:()->Long
):AdsLoader {
    private var player:Player?=null
    private var listener:AdsLoader.EventListener?=null
    private var state:AdPlaybackState?=null
    private var pending=false
    private var started=false
    private fun publish(value:AdPlaybackState){state=value;listener?.onAdPlaybackState(value)}
    private fun skip(){
        if(!pending)return
        pending=false
        state?.let{publish(it.withSkippedAdGroup(0))}
    }
    private val checkGate:()->Unit={if(pending&&!started&&!eligible())skip()}
    private val playbackListener=object:Player.Listener{
        override fun onEvents(player:Player,events:Player.Events){
            if(!pending)return
            if(player.isPlayingAd&&player.currentMediaItem?.mediaId==mediaId)started=true
            checkGate()
        }
        override fun onPositionDiscontinuity(old:Player.PositionInfo,new:Player.PositionInfo,reason:Int){
            if(pending&&started&&old.mediaItem?.mediaId==mediaId&&old.adGroupIndex!=C.INDEX_UNSET&&
                (new.adGroupIndex==C.INDEX_UNSET||old.mediaItemIndex!=new.mediaItemIndex)){
                pending=false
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
        listener=eventListener
        player?.addListener(playbackListener)
        gate.add(checkGate)
        val existing=state
        if(existing!=null){eventListener.onAdPlaybackState(existing);checkGate();return}
        // A paused/resumed session must not acquire a pre-roll solely on open.
        val p=player
        val resumed=p!=null&&p.currentMediaItem?.mediaId==mediaId&&p.contentPosition>1000L
        pending=eligible()&&!resumed&&p?.playWhenReady==true&&gate.cadence.claim(clock())
        publish(if(pending)AdPlaybackState(adsId,0L).withAdCount(0,1)
            .withAvailableAdUri(0,0,uri).withAdDurationsUs(arrayOf(longArrayOf(12_434_000L)))
            else AdPlaybackState(adsId))
    }
    override fun stop(adsMediaSource:AdsMediaSource,eventListener:AdsLoader.EventListener){
        if(listener!==eventListener)return
        listener=null
        gate.remove(checkGate)
        player?.removeListener(playbackListener)
        // Never replay a previously scheduled spot on a prepare retry.
        skip()
    }
    override fun handlePrepareComplete(adsMediaSource:AdsMediaSource,adGroupIndex:Int,adIndexInAdGroup:Int){}
    override fun handlePrepareError(adsMediaSource:AdsMediaSource,adGroupIndex:Int,adIndexInAdGroup:Int,exception:IOException){
        if(!pending)return
        pending=false
        state?.let{publish(it.withAdLoadError(adGroupIndex,adIndexInAdGroup))}
    }
    override fun release(){
        gate.remove(checkGate);player?.removeListener(playbackListener);player=null;listener=null;pending=false
    }
}
