package br.com.timachado.neromusic

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.common.PlaybackException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal fun neroNetworkKey(context:Context):Long? = runCatching {
    context.getSystemService(ConnectivityManager::class.java)?.activeNetwork?.networkHandle
}.getOrNull()

internal fun neroNetworkUsable(context:Context):Boolean = try {
    val cm=context.getSystemService(ConnectivityManager::class.java)
    val net=cm?.activeNetwork
    net!=null && cm?.getNetworkCapabilities(net)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
} catch (_:SecurityException) { true }

internal fun neroAudioAddressKey(id:String,economical:Boolean,network:Long?) =
    "audio:$network:$economical:$id"

internal fun neroCanRecoverAudio(sameSelection:Boolean,sameError:Boolean,idle:Boolean,
    requested:Boolean,follower:Boolean,expired:Boolean):Boolean =
    sameSelection && sameError && idle && requested && !follower && !expired

internal fun neroAudioReason(code:Int,http:Int?,network:Boolean,source:Boolean):String {
    val reason=when {
        http==401 -> "A fonte exige acesso autorizado à faixa."
        http==403 -> "A fonte recusou o acesso à faixa."
        http==404||http==410 -> "Faixa indisponível na fonte."
        http==429 -> "Limite temporário da fonte. Aguarde antes de tentar novamente."
        http!=null -> "A fonte de áudio não respondeu como esperado."
        network || code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Conexão interrompida ao carregar a faixa."
        code in 3000..3999 -> "Não foi possível ler o formato do áudio."
        code in 4000..4999 -> "O aparelho não conseguiu decodificar o áudio."
        code in 5000..5999 -> "Falha na saída de áudio do aparelho."
        source -> "Não foi possível obter o áudio desta faixa."
        else -> neroPlaybackErrorText(code)
    }
    return reason+" · Media3 "+code+(http?.let{" · HTTP "+it}?:"")
}

internal fun neroAudioTerminalSource(chain:List<Throwable>):Boolean =
    chain.any{it is NeroNoAudioStream || it is NeroNoTrackDuration ||
        it.javaClass.simpleName in setOf("ContentNotAvailableException","AgeRestrictedContentException",
            "GeographicRestrictionException","ReCaptchaException","PaidContentException","PrivateContentException")}

internal fun neroSourceDetail(chain:List<Throwable>):String {
    if(chain.none{it is NeroAudioResolveFailure})return ""
    val kind=chain.map{it.javaClass.simpleName}.firstOrNull{it in setOf(
        "ContentNotAvailableException","AgeRestrictedContentException","GeographicRestrictionException",
        "ParsingException","ReCaptchaException","ExtractionException","NeroNoAudioStream","NeroNoTrackDuration"
    )}
    return when(kind){
        "NeroNoAudioStream" -> " · Sem formato compatível"
        "NeroNoTrackDuration" -> " · Duração indisponível"
        "ContentNotAvailableException","AgeRestrictedContentException","GeographicRestrictionException" -> " · Conteúdo indisponível"
        "ReCaptchaException" -> " · A fonte exige verificação"
        "ParsingException","ExtractionException" -> " · Leitura do catálogo"
        else -> " · Carregamento da fonte"
    }
}

internal class NeroNoAudioStream:java.io.IOException()
internal class NeroNoTrackDuration:java.io.IOException()
internal class NeroAudioResolveFailure(cause:Throwable):java.io.IOException("Falha ao obter áudio",cause)

// Same-process, in-memory diagnostic only. Controller IPC can lose nested causes.
internal object NeroAudioReport {
    data class Failure(val id:String,val index:Int,val code:Int,val message:String)
    private val state=kotlinx.coroutines.flow.MutableStateFlow<Failure?>(null)
    val current:kotlinx.coroutines.flow.StateFlow<Failure?> = state
    fun clear(){state.value=null}
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun record(id:String,code:Int,http:Int?,chain:List<Throwable>,index:Int=-1){
        val stuck=chain.filterIsInstance<androidx.media3.common.util.StuckPlayerException>().firstOrNull()?.stuckType
        val detail=neroEngineFault(code,stuck)?.let{" · "+it}.orEmpty()
        state.value=Failure(id,index,code,neroAudioReason(code,http,
            chain.any{it is SocketTimeoutException || it is UnknownHostException || it is java.net.ConnectException},
            chain.any{it is NeroAudioResolveFailure})+neroSourceDetail(chain)+detail)
    }
    // Do not lose the cause when a failed item first enters the current
    // timeline in the same event batch as an error.
    fun retain(id:String?,index:Int,code:Int?,idle:Boolean){
        val report=state.value?:return
        if(id!=report.id||index!=report.index||
            (code!=null&&code!=report.code)||(code==null&&!idle))clear()
    }
    fun message(id:String,code:Int)=state.value?.takeIf{it.id==id&&it.code==code}?.message
}
