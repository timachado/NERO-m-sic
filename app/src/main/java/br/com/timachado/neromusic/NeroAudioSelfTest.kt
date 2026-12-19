package br.com.timachado.neromusic

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.File
import kotlin.math.sin

// Original two-second diagnostic tones, generated offline; no user files or media queue touched.
internal fun neroDiagnosticWav(frequency:Int):ByteArray {
    require(frequency in 200..1000)
    val rate=16000
    val samples=rate*2
    val bytes=ByteBuffer.allocate(44+samples*2).order(ByteOrder.LITTLE_ENDIAN)
    fun tag(value:String){bytes.put(value.toByteArray(Charsets.US_ASCII))}
    tag("RIFF");bytes.putInt(36+samples*2);tag("WAVE");tag("fmt ")
    bytes.putInt(16);bytes.putShort(1);bytes.putShort(1);bytes.putInt(rate)
    bytes.putInt(rate*2);bytes.putShort(2);bytes.putShort(16)
    tag("data");bytes.putInt(samples*2)
    repeat(samples){i->
        val envelope=minOf(1.0,i/320.0,(samples-1-i)/320.0)
        bytes.putShort((sin(2.0*Math.PI*frequency*i/rate)*1800*envelope).toInt().toShort())
    }
    return bytes.array()
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable internal fun NeroAudioSelfTest(){
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    val playback=LocalNeroNowPlaying.current
    var visible by remember(owner){mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(owner){
        val listener=LifecycleEventObserver{_,_->visible=owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)}
        owner.lifecycle.addObserver(listener)
        onDispose{owner.lifecycle.removeObserver(listener)}
    }
    var running by remember{mutableStateOf(false)}
    var result by remember{mutableStateOf<String?>(null)}
    val testId=remember{java.util.UUID.randomUUID().toString()}
    LaunchedEffect(visible,playback.playing,playback.buffering){
        if(!visible||playback.playing||playback.buffering)running=false
    }
    LaunchedEffect(running){
        if(!running)return@LaunchedEffect
        val dir=File(context.cacheDir,"nero-audio-check-"+testId)
        var player:ExoPlayer?=null
        try{
            val files=withContext(Dispatchers.IO){
                check(dir.mkdirs()||dir.isDirectory)
                listOf(440,660).mapIndexed{index,frequency->
                    File(dir,"tone-$index.wav").apply{writeBytes(neroDiagnosticWav(frequency))}
                }
            }
            val test=ExoPlayer.Builder(context).build()
            player=test
            test.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),false)
            test.setHandleAudioBecomingNoisy(true)
            test.volume=0.55f
            var second=false
            test.addListener(object:Player.Listener{
                override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){
                    if(test.currentMediaItemIndex==1&&reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)second=true
                }
                override fun onPlayerError(error:PlaybackException){
                    result="Teste local falhou · Media3 "+error.errorCode
                    running=false
                }
                override fun onPlaybackStateChanged(state:Int){
                    if(state==Player.STATE_ENDED){
                        result=if(second)"Teste local passou: duas faixas e avanço automático." else "Teste local: avanço automático não confirmado."
                        running=false
                    }
                }
            })
            test.setMediaItems(files.map{MediaItem.fromUri(Uri.fromFile(it))})
            test.prepare()
            test.play()
            delay(15000)
            result="Teste local excedeu o tempo de reprodução."
            running=false
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){result="Não foi possível iniciar o teste local.";running=false}
        finally{player?.release();dir.deleteRecursively()}
    }
    OutlinedButton(enabled=visible&&!playback.playing&&!playback.buffering,
        onClick={if(running){result="Teste cancelado.";running=false}else{result=null;running=true}},
        modifier=Modifier.fillMaxWidth()){
        Text(if(running)"Parar teste local" else "Testar motor de áudio (4 s)")
    }
    Text("Pause a música antes do teste. Você ouvirá dois tons curtos sem internet.",style=MaterialTheme.typography.bodySmall)
    result?.let{Text(it,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.primary)}
}
