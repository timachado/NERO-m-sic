package br.com.timachado.neromusic

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun neroStageWide(width:Float,height:Float)=width>=520f && width>height*1.12f
internal fun neroStageProgress(position:Long,duration:Long):Float =
    if(duration<=0)0f else (position.toFloat()/duration).coerceIn(0f,1f)

@Composable
internal fun NeroStageArt(track:Track?,cover:String?,motion:Boolean,modifier:Modifier) {
    val art=track to if(track==null)cover else null
    val draw:@Composable (Pair<Track?,String?>)->Unit={ (local,remote) ->
        if(remote!=null)NeroArtwork(model=remote,contentDescription="Capa da faixa",contentScale=ContentScale.Crop,modifier=Modifier.fillMaxSize(),large=true)
        else LocalArtwork(local,Modifier.fillMaxSize(),large=true)
    }
    if(motion)Crossfade(targetState=art,modifier=modifier,animationSpec=tween(420),label="Capa",content=draw)
    else Box(modifier){draw(art)}
}

@Composable
internal fun NeroStage(
    track:Track?,cover:String?,title:String,artist:String,playing:Boolean,ready:Boolean,
    position:Long,duration:Long,previous:Boolean,next:Boolean,eco:Boolean,
    onExit:()->Unit,onPrevious:()->Unit,onPlay:()->Unit,onNext:()->Unit,onLyrics:()->Unit,
    onQueue:()->Unit,elapsed:String,total:String
){
    BackHandler(onBack=onExit)
    val colors=MaterialTheme.colorScheme
    val accent=colors.primary
    val secondary=colors.secondary
    val zoom=animateFloatAsState(if(playing||eco)1f else .956f,tween(if(eco)0 else 380),label="Capa em pausa")
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=18.dp,vertical=6.dp)){
        val wide=neroStageWide(maxWidth.value,maxHeight.value)
        val size=if(wide)minOf(maxWidth*.45f,maxHeight-12.dp,490.dp)
            else minOf(maxWidth,(maxHeight-298.dp).coerceAtLeast(160.dp),460.dp)
        val artwork:@Composable ()->Unit={
            val shape=RoundedCornerShape(26.dp)
            Box(Modifier.size(size.coerceAtLeast(1.dp)).graphicsLayer {
                scaleX=zoom.value
                scaleY=zoom.value
            }.clip(shape).background(colors.surfaceVariant)
                .border(1.dp,Brush.linearGradient(listOf(secondary,accent.copy(alpha=.18f),accent)),shape)
                .padding(1.dp).clip(RoundedCornerShape(25.dp))){
                NeroStageArt(track,cover,!eco,Modifier.fillMaxSize())
            }
        }
        val controls:@Composable ()->Unit={
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
                Text(title.ifBlank{"Nenhuma faixa"},textAlign=TextAlign.Center,fontWeight=FontWeight.Bold,
                    fontSize=25.sp,lineHeight=30.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(displayArtistName(artist),color=secondary,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.height(16.dp))
                val progress=neroStageProgress(position,duration)
                LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth().height(4.dp),
                    color=accent,trackColor=Color.White.copy(alpha=.14f))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Text(elapsed,style=MaterialTheme.typography.labelSmall)
                    Text(total,style=MaterialTheme.typography.labelSmall)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                    IconButton(onClick=onPrevious,enabled=previous){Icon(Icons.Default.SkipPrevious,"Anterior",Modifier.size(34.dp))}
                    Box(Modifier.size(82.dp).background(accent.copy(alpha=.12f),CircleShape),contentAlignment=Alignment.Center){
                        FilledIconButton(onClick=onPlay,enabled=ready,modifier=Modifier.size(70.dp)){
                            Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,if(playing)"Pausar" else "Reproduzir",Modifier.size(42.dp))
                        }
                    }
                    IconButton(onClick=onNext,enabled=next){Icon(Icons.Default.SkipNext,"Próxima",Modifier.size(34.dp))}
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                    TextButton(onClick=onLyrics,enabled=ready&&title.isNotBlank()){Text("Letras")}
                    TextButton(onClick=onQueue,enabled=ready){Text("Fila")}
                }
            }
        }
        val header:@Composable ()->Unit={
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text("NERO   /   PALCO",color=accent,fontWeight=FontWeight.Bold,letterSpacing=2.sp,
                    modifier=Modifier.weight(1f),maxLines=1,fontSize=12.sp)
                IconButton(onClick=onExit){Icon(Icons.Default.FullscreenExit,"Sair do modo Palco")}
            }
        }
        if(wide){
            Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically){
                artwork()
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.Center){
                    header()
                    controls()
                }
            }
        }else{
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.SpaceEvenly){
                header()
                artwork()
                Spacer(Modifier.height(12.dp))
                controls()
            }
        }
    }
}
