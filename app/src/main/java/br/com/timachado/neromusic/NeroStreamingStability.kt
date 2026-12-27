package br.com.timachado.neromusic

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// Larger forward reserve for streaming, not an offline cache. Keep the
// per-track byte threshold; do not enlarge the audio output or video renderer.
internal object NeroStreamingReserve {
    const val minMs=60000
    const val maxMs=90000
    const val startMs=2500
    const val rebufferMs=7500
}
internal fun neroTransientTransport(code:Int,http:Int?):Boolean =
    if(http!=null) http==408||http in 500..599
    else code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED||
        code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT

internal data class NeroInterruptionStatus(val target:NeroHandoffTarget,
    val stalls:Int=0,val underruns:Int=0,val pauseReason:Int?=null){
    val message:String get(){
        val parts=mutableListOf<String>()
        if(stalls>0)parts.add("carregamento "+stalls)
        if(underruns>0)parts.add("saída de áudio "+underruns)
        pauseReason?.let{parts.add(when(it){
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "foco de áudio"
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "saída desconectada"
            Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> "fim sinalizado pelo player"
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "comando de pausa"
            else -> "pausa "+it
        })}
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
    private fun result():NeroInterruptionStatus?{
        val t=target?:return null
        if(stalls==0&&underruns==0&&reason==null)return null
        return NeroInterruptionStatus(t,stalls,underruns,reason)
    }
    fun sample(next:NeroHandoffTarget?,reset:Boolean,playing:Boolean,requested:Boolean,
        buffering:Boolean,suppressed:Boolean,position:Long):NeroInterruptionStatus?{
        if(next!=target||reset){target=next;started=false;inGap=false;stalls=0;underruns=0;reason=null}
        if(target==null)return null
        if(!requested||suppressed){started=false;inGap=false;return result()}
        if(playing){started=true;inGap=false;reason=null}
        else if(started&&buffering&&position>=1000L&&!inGap){
            stalls++;inGap=true
        }
        return result()
    }
    fun pause(next:NeroHandoffTarget?,pauseReason:Int,position:Long,duration:Long):NeroInterruptionStatus?{
        if(next!=target)return result()
        if(started&&position>=1000L&&(duration==C.TIME_UNSET||duration<=0L||position<duration-2000L))
            reason=pauseReason
        started=false;inGap=false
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
