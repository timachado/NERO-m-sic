package br.com.timachado.neromusic

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class NeroQueueDeviceTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private inline fun <T> main(crossinline action:()->T):T {
        var result:Result<T>?=null
        instrumentation.runOnMainSync { result=runCatching{action()} }
        return result!!.getOrThrow()
    }
    private fun waitFor(description:String,timeout:Long=15000L,check:()->Boolean){
        val deadline=SystemClock.elapsedRealtime()+timeout
        while(SystemClock.elapsedRealtime()<deadline){
            if(main{check()})return
            Thread.sleep(40L)
        }
        throw AssertionError("Timed out: "+description)
    }
    // A WAV container with zero PCM samples: no song, network or source resolver.
    // Its only purpose is a deterministic short Media3 playback fixture.
    private fun silentFixture(file:File,seconds:Int){
        val rate=16000
        val dataLength=rate*seconds*2
        val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36+dataLength).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1.toShort()).putShort(1.toShort())
        header.putInt(rate).putInt(rate*2).putShort(2.toShort()).putShort(16.toShort())
        header.put("data".toByteArray()).putInt(dataLength)
        FileOutputStream(file).use{stream->stream.write(header.array());stream.write(ByteArray(dataLength))}
    }
    @Test fun actualServiceAdvancesThenHonorsManualPauseAndResumes(){
        val context=instrumentation.targetContext
        val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val file=File(context.cacheDir,"nero-queue-device-fixture.wav")
        silentFixture(file,3)
        val items=(1..3).map{idx->MediaItem.Builder().setMediaId("test-queue-"+idx)
            .setUri(Uri.fromFile(file)).setMediaMetadata(MediaMetadata.Builder().setTitle("Test "+idx).build()).build()}
        val token=SessionToken(context,ComponentName(context,PlaybackService::class.java))
        val future=main{MediaController.Builder(context,token).buildAsync()}
        val controller=future.get(20,TimeUnit.SECONDS)
        try{
            main{
                controller.setMediaItems(items,0,0L)
                controller.prepare()
                controller.play()
            }
            waitFor("first track actually playing"){
                controller.isPlaying&&controller.currentMediaItem?.mediaId=="test-queue-1"&&controller.currentPosition>150L
            }
            waitFor("second track automatically playing"){
                controller.playerError?.let{throw AssertionError(it)}
                controller.isPlaying&&controller.currentMediaItem?.mediaId!="test-queue-1"&&controller.currentPosition>150L
            }
            val second=main{controller.currentMediaItem?.mediaId}
            main{controller.pause()}
            Thread.sleep(3600L)
            main{
                assertEquals(second,controller.currentMediaItem?.mediaId)
                assertFalse(controller.playWhenReady)
                assertFalse(controller.isPlaying)
                controller.play()
            }
            waitFor("third track automatically playing"){
                controller.playerError?.let{throw AssertionError(it)}
                controller.isPlaying&&controller.currentMediaItem?.mediaId!=second&&
                    controller.currentMediaItem?.mediaId!="test-queue-1"&&controller.currentPosition>150L
            }
            waitFor("final track ends without restart"){
                controller.playbackState==Player.STATE_ENDED
            }
            val last=main{controller.currentMediaItem?.mediaId}
            Thread.sleep(900L)
            main{
                assertEquals(last,controller.currentMediaItem?.mediaId)
                assertFalse(controller.isPlaying)
            }
        }finally{
            main{controller.pause();controller.stop();controller.clearMediaItems();controller.release();activity.finish()}
            file.delete()
        }
    }
}
