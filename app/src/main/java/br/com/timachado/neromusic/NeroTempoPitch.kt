package br.com.timachado.neromusic

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import java.util.Locale

internal data class NeroTempoPitch(val speedSteps:Int=10,val semitones:Int=0){
    val speed:Float get()=speedSteps.coerceIn(5,20)/10f
    val pitch:Float get()=2.0.pow(semitones.coerceIn(-12,12)/12.0).toFloat()
    fun parameters()=PlaybackParameters(speed,pitch)
    companion object{
        fun from(p:PlaybackParameters)=NeroTempoPitch(
            (p.speed*10).roundToInt().coerceIn(5,20),
            (12*ln(p.pitch.toDouble())/ln(2.0)).roundToInt().coerceIn(-12,12))
    }
}
internal fun neroCanAdjustTempoPitch(itemMatches:Boolean,video:Boolean,together:Boolean,commandAvailable:Boolean,premium:Boolean)=
    premium&&itemMatches&&!video&&!together&&commandAvailable
internal fun neroResetTempoPitch(player:Player){
    if(player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)&&player.playbackParameters!=PlaybackParameters.DEFAULT)
        player.setPlaybackParameters(PlaybackParameters.DEFAULT)
}
@Composable
private fun TempoPitchRow(icon:ImageVector,label:String,value:String,enabled:Boolean,minus:Boolean,plus:Boolean,onMinus:()->Unit,onPlus:()->Unit){
    Surface(shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surfaceVariant){
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Icon(icon,null,tint=MaterialTheme.colorScheme.primary)
                Text(label,fontWeight=FontWeight.Medium)
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                IconButton(enabled=enabled&&minus,onClick=onMinus){Icon(Icons.Default.Remove,"Diminuir "+label)}
                Text(value,modifier=Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                IconButton(enabled=enabled&&plus,onClick=onPlus){Icon(Icons.Default.Add,"Aumentar "+label)}
            }
        }
    }
}
@Composable
internal fun NeroTempoPitchDialog(player:Player,mediaId:String,onClose:()->Unit){
    fun available()=neroCanAdjustTempoPitch(
        mediaId.isNotBlank()&&player.currentMediaItem?.mediaId==mediaId,
        player.currentMediaItem?.isNeroVideo()==true,
        TogetherFollowerPlayback.ownsCurrentMedia(mediaId),
        player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH),NeroPlaybackAccess.allowed())
    var enabled by remember(player,mediaId){mutableStateOf(available())}
    var draft by remember(player,mediaId){mutableStateOf(NeroTempoPitch.from(player.playbackParameters))}
    var error by remember(player,mediaId){mutableStateOf<String?>(null)}
    DisposableEffect(player,mediaId){
        val listener=object:Player.Listener{
            override fun onEvents(p:Player,events:Player.Events){enabled=available()}
        }
        player.addListener(listener);enabled=available()
        onDispose{player.removeListener(listener)}
    }
    AlertDialog(onDismissRequest=onClose,title={Text("Tempo e tonalidade")},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Ajuste a velocidade e o tom de forma independente.",style=MaterialTheme.typography.bodyMedium)
                TempoPitchRow(Icons.Default.Speed,"Velocidade",String.format(Locale.forLanguageTag("pt-BR"),"%.1f×",draft.speed),enabled,draft.speedSteps>5,draft.speedSteps<20,
                    onMinus={draft=draft.copy(speedSteps=draft.speedSteps-1)},onPlus={draft=draft.copy(speedSteps=draft.speedSteps+1)})
                val tone=if(draft.semitones>0)"+"+draft.semitones else draft.semitones.toString()
                TempoPitchRow(Icons.Default.Tune,"Tom (semitons)",tone,enabled,draft.semitones> -12,draft.semitones<12,
                    onMinus={draft=draft.copy(semitones=draft.semitones-1)},onPlus={draft=draft.copy(semitones=draft.semitones+1)})
                Text("O ajuste não altera o arquivo original e será restaurado ao trocar de faixa.",style=MaterialTheme.typography.bodySmall)
                if(!enabled)Text("Ajuste indisponível neste momento. Use uma faixa de áudio fora do NERO Together.",color=MaterialTheme.colorScheme.error)
                error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                TextButton(enabled=enabled,onClick={draft=NeroTempoPitch();error=null},modifier=Modifier.fillMaxWidth()){Text("Restaurar padrão")}
            }
        },
        confirmButton={TextButton(enabled=enabled,onClick={
            if(!available()){enabled=false;return@TextButton}
            try{player.setPlaybackParameters(draft.parameters());onClose()}
            catch(_:Exception){error="Não foi possível ajustar esta reprodução."}
        }){Text("Aplicar")}},
        dismissButton={TextButton(onClick=onClose){Text("Cancelar")}})
}
