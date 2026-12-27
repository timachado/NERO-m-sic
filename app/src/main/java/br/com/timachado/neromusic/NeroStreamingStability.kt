package br.com.timachado.neromusic

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// Larger forward reserve for streaming, not an offline cache. Keep the
// per-track byte threshold; do not enlarge the audio output or video renderer.
internal object NeroStreamingReserve {
    const val minMs=60000
    const val maxMs=90000
    const val startMs=2500
    const val rebufferMs=7500
    // Let Media3 detect a completely stalled loader rather than another polling loop.
    const val stuckBufferingMs=45000
}
internal fun neroTransientTransport(code:Int,http:Int?):Boolean =
    if(http!=null) http==408||http in 500..599
    else code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED||
        code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT

internal data class NeroInterruptionStatus(val target:NeroHandoffTarget,
    val stalls:Int=0,val underruns:Int=0,val pauseReason:Int?=null,
    val fault:String?=null,val suppression:Int?=null,val commandOrigin:String?=null){
    val message:String get(){
        val parts=mutableListOf<String>()
        if(stalls>0)parts.add("carregamento "+stalls)
        if(underruns>0)parts.add("saída de áudio "+underruns)
        pauseReason?.let{parts.add(when(it){
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "foco de áudio"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "saída desconectada"
            Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> "fim sinalizado pelo player"
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "comando de pausa"+(commandOrigin?.let{" ("+it+")"}?:"")
            Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE -> "comando remoto"
            Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG -> "reprodução interrompida por supressão prolongada"
            else -> "pausa "+it
        })}
        suppression?.let{parts.add(if(it==Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)"foco de áudio temporário" else "supressão de áudio "+it)}
        fault?.let{parts.add(it)}
        return "Diagnóstico desta faixa · "+parts.joinToString(" · ")
    }
}
// In-memory, selection-scoped observation. No timers, I/O, playback commands,
// track skips or automatic resumption.
internal class NeroInterruptionMeter {
    private var target:NeroHandoffTarget?=null
    private var started=false
    private var inGap=false
    private var stalls=0
    private var underruns=0
    private var reason:Int?=null
    private var fault:String?=null
    private var suppression:Int?=null
    private var commandOrigin:String?=null
    private fun result():NeroInterruptionStatus?{
        val t=target?:return null
        if(stalls==0&&underruns==0&&reason==null&&fault==null&&suppression==null)return null
        return NeroInterruptionStatus(t,stalls,underruns,reason,fault,suppression,commandOrigin)
    }
    fun sample(next:NeroHandoffTarget?,reset:Boolean,playing:Boolean,requested:Boolean,
        buffering:Boolean,suppressed:Boolean,position:Long):NeroInterruptionStatus?{
        if(next!=target||reset){target=next;started=false;inGap=false;stalls=0;underruns=0;reason=null;fault=null;suppression=null;commandOrigin=null}
        if(target==null)return null
        if(!requested||suppressed){started=false;inGap=false;return result()}
        if(playing){started=true;inGap=false}
        else if(started&&buffering&&position>=1000L&&!inGap){
            stalls++;inGap=true
        }
        return result()
    }
    fun pause(next:NeroHandoffTarget?,pauseReason:Int,position:Long,duration:Long,origin:String?=null):NeroInterruptionStatus?{
        if(next!=target)return result()
        if(started&&position>=1000L&&(duration==C.TIME_UNSET||duration<=0L||position<duration-2000L))
            {reason=pauseReason;commandOrigin=origin}
        started=false;inGap=false
        return result()
    }
    fun suppress(next:NeroHandoffTarget?,value:Int,position:Long):NeroInterruptionStatus?{
        if(next==target&&target!=null&&started&&position>=1000L&&value!=Player.PLAYBACK_SUPPRESSION_REASON_NONE)suppression=value
        return result()
    }
    fun failure(next:NeroHandoffTarget?,value:String):NeroInterruptionStatus?{
        if(next==target&&target!=null&&started)fault=value
        return result()
    }
    fun underrun(next:NeroHandoffTarget?,position:Long):NeroInterruptionStatus?{
        if(next==target&&target!=null&&started&&!inGap&&position>=1000L)underruns++
        return result()
    }
}
internal object NeroInterruptionTrace {
    private val mutable=MutableStateFlow<NeroInterruptionStatus?>(null)
    val status:StateFlow<NeroInterruptionStatus?> = mutable
    fun update(status:NeroInterruptionStatus?){mutable.value=status}
    fun clear(){mutable.value=null}
}

// Recovery is restricted to documented engine stalls or actual audio-output errors.
// No access errors, source switching, timer override, or force-play on stopped audio.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun neroEngineFault(code:Int,stuckType:Int?):String?=when{
    stuckType==StuckPlayerException.STUCK_BUFFERING_NOT_LOADING||
        stuckType==StuckPlayerException.STUCK_BUFFERING_NO_PROGRESS->"motor sem progresso de carregamento"
    stuckType==StuckPlayerException.STUCK_PLAYING_NO_PROGRESS->"motor sem progresso de reprodução"
    stuckType!=null->null
    code in setOf(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED)->"falha da saída de áudio"
    else->null
}
internal class NeroEngineRecoveryBudget {
    private var target:NeroHandoffTarget?=null
    private var attempted=false
    fun select(next:NeroHandoffTarget?){if(target!=next){target=next;attempted=false}}
    fun claim(next:NeroHandoffTarget,hadProgress:Boolean,requested:Boolean,suppressed:Boolean,
        blocked:Boolean,fault:String?):Boolean{
        select(next)
        if(attempted||!hadProgress||!requested||suppressed||blocked||fault==null)return false
        attempted=true
        return true
    }
}
// Only a recent, matching, accepted media command can be attributed to a controller.
// No package, uid, account, title or source address is stored.
internal object NeroPauseOrigin {
    private data class Command(val target:NeroHandoffTarget,val at:Long,val fromApp:Boolean)
    private var recent:Command?=null
    fun record(target:NeroHandoffTarget,at:Long,fromApp:Boolean){recent=Command(target,at,fromApp)}
    fun take(target:NeroHandoffTarget?,at:Long):String?{
        val pending=recent
        recent=null
        return pending?.takeIf{it.target==target&&at-it.at in 0L..1000L}
            ?.let{if(it.fromApp)"NERO" else "controle externo"}
    }
    fun clear(){recent=null}
}
