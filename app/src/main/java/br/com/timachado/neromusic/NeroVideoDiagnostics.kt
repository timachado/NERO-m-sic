package br.com.timachado.neromusic

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal class NeroCompatibleVideoUnavailable:IOException("No compatible video")
internal enum class NeroVideoFailure(val label:String){
    FORMAT("A fonte não ofereceu faixas de áudio e vídeo compatíveis nesta qualidade."),
    HTTP("A fonte de vídeo retornou um erro HTTP."),
    NETWORK("Falha de conexão ao carregar o vídeo."),
    DECODER("O aparelho não conseguiu decodificar o vídeo."),
    SOURCE("Não foi possível abrir a fonte de vídeo."),
    OTHER("Não foi possível iniciar o vídeo.")
}
internal fun neroVideoFailure(code:Int,noFormat:Boolean,http:Int?,network:Boolean):NeroVideoFailure=when{
    http!=null||code==PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS->NeroVideoFailure.HTTP
    noFormat->NeroVideoFailure.FORMAT
    network||code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED||code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT->NeroVideoFailure.NETWORK
    code in 4001..4006->NeroVideoFailure.DECODER
    code in 2000..2999||code in 3000..3999->NeroVideoFailure.SOURCE
    else->NeroVideoFailure.OTHER
}
internal data class NeroVideoDiagnostic(val mediaId:String,val quality:Int,val reason:NeroVideoFailure,val code:Int,val http:Int?){
    // Do not expose media ID, title, artist, URL, exception messages, tokens or stack traces.
    val report:String get()="VIDEO_"+reason.name+" / Media3 "+code+(http?.let{" / HTTP "+it}?:"")
    val label:String get()=when(http){
        401->"A fonte exige acesso autorizado ao vídeo."
        403->"A fonte recusou o acesso ao vídeo."
        404,410->"Vídeo indisponível na fonte."
        429->"Limite temporário da fonte. Aguarde antes de tentar novamente."
        else->reason.label
    }
}
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object NeroVideoDiagnostics{
    private val state=MutableStateFlow<NeroVideoDiagnostic?>(null)
    val current=state.asStateFlow()
    fun clear(){state.value=null}
    fun record(id:String,quality:Int,error:PlaybackException){
        val chain=generateSequence<Throwable>(error){it.cause}.take(12).toList()
        val http=neroVideoHttpStatus(chain)
        val noFormat=chain.any{it is NeroCompatibleVideoUnavailable}
        val network=chain.any{it is SocketTimeoutException||it is UnknownHostException}
        state.value=NeroVideoDiagnostic(id,quality,neroVideoFailure(error.errorCode,noFormat,http,network),error.errorCode,http)
    }
}

// Only one native fallback, while the selected video still has explicit play intent.
internal fun neroNativeSplitFallbackAllowed(missingCombined:Boolean,alreadySplit:Boolean,playRequested:Boolean):Boolean =
    missingCombined&&!alreadySplit&&playRequested

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun neroVideoHttpStatus(chain:List<Throwable>):Int? =
    chain.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode?.takeIf{it in 100..599}

// One attempt per selected item/quality/index, not per failure or buffering event.
internal data class NeroVideoSelection(val mediaId:String,val quality:Int,val index:Int)
internal class NeroVideoRetryBudget{
    private var selected:NeroVideoSelection?=null
    private var used=false
    fun select(selection:NeroVideoSelection?){
        if(selected!=selection){selected=selection;used=false}
    }
    fun tryUse(selection:NeroVideoSelection,http:Int?,playRequested:Boolean):Boolean{
        select(selection)
        if(used||http!=403||!playRequested)return false
        used=true
        return true
    }
}
