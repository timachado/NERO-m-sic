package br.com.timachado.neromusic

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Bounded 16 kHz PCM16 mono conversion, keeping the server's existing WAV contract.
internal class NeroLyricsPcm(private val rate:Int,private val channels:Int){
    init{require(rate in 8000..192000&&channels in 1..8)}
    private val wav=ByteArray(44+16000*2*300)
    private var offset=44
    private var phase=0
    private var sum=0L
    private var count=0
    private var frames=0L
    fun append(data:ByteBuffer){
        val pcm=data.order(ByteOrder.LITTLE_ENDIAN)
        require(pcm.remaining()%(channels*2)==0)
        while(pcm.remaining()>=channels*2){
            require(++frames<=rate.toLong()*300)
            var mixed=0
            repeat(channels){mixed+=pcm.short.toInt()}
            val mono=mixed/channels
            sum+=mono;count++;phase+=16000
            while(phase>=rate){
                require(offset+2<=wav.size)
                val sample=if(count>0)(sum/count).toInt() else mono
                wav[offset++]=sample.toByte();wav[offset++]=(sample shr 8).toByte()
                phase-=rate;sum=0;count=0
            }
        }
    }
    fun finish():ByteArray{
        require(offset>44)
        val header=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(offset-8)
        header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
        header.putShort(1.toShort()).putShort(1.toShort()).putInt(16000).putInt(32000)
        header.putShort(2.toShort()).putShort(16.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII)).putInt(offset-44)
        return wav.copyOf(offset)
    }
    fun clear(){wav.fill(0)}
}

internal suspend fun decodeLyricsAudio(context:Context,uri:Uri):ByteArray{
    require(uri.scheme=="content")
    val extractor=MediaExtractor()
    var codec:MediaCodec?=null
    var started=false
    var pcm:NeroLyricsPcm?=null
    try{
        extractor.setDataSource(context,uri,null)
        val index=(0 until extractor.trackCount).firstOrNull{
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
        }?:error("No audio track")
        val format=extractor.getTrackFormat(index)
        if(format.containsKey(MediaFormat.KEY_DURATION))require(format.getLong(MediaFormat.KEY_DURATION) in 1..300000000L)
        extractor.selectTrack(index)
        val mime=requireNotNull(format.getString(MediaFormat.KEY_MIME))
        fun createPcm(f:MediaFormat):NeroLyricsPcm{
            require(!f.containsKey(MediaFormat.KEY_PCM_ENCODING)||f.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_16BIT)
            return NeroLyricsPcm(f.getInteger(MediaFormat.KEY_SAMPLE_RATE),f.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
        }
        val deadline=SystemClock.elapsedRealtime()+90000
        if(mime=="audio/raw"){
            val accumulator=createPcm(format);pcm=accumulator
            val buffer=ByteBuffer.allocate(1024*1024)
            while(true){
                currentCoroutineContext().ensureActive()
                check(SystemClock.elapsedRealtime()<deadline)
                require(extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED==0)
                buffer.clear()
                val size=extractor.readSampleData(buffer,0)
                if(size<0)break
                require(size<=buffer.capacity())
                buffer.position(0);buffer.limit(size);accumulator.append(buffer)
                if(!extractor.advance())break
            }
        }else{
            val decoder=MediaCodec.createDecoderByType(mime);codec=decoder
            decoder.configure(format,null,null,0);decoder.start();started=true
            val info=MediaCodec.BufferInfo()
            var inputDone=false
            var outputDone=false
            while(!outputDone){
                currentCoroutineContext().ensureActive()
                check(SystemClock.elapsedRealtime()<deadline)
                if(!inputDone){
                    val i=decoder.dequeueInputBuffer(10000)
                    if(i>=0){
                        val buffer=requireNotNull(decoder.getInputBuffer(i));buffer.clear()
                        val time=extractor.sampleTime
                        if(time<0){
                            decoder.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true
                        }else{
                            require(time<=300000000L&&extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED==0)
                            val size=extractor.readSampleData(buffer,0)
                            if(size<0){decoder.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true}
                            else{require(size<=buffer.capacity());decoder.queueInputBuffer(i,0,size,time,0);extractor.advance()}
                        }
                    }
                }
                val out=decoder.dequeueOutputBuffer(info,10000)
                when{
                    out==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED->{check(pcm==null);pcm=createPcm(decoder.outputFormat)}
                    out>=0->{
                        try{
                            if(info.size>0&&info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0){
                                val target=pcm?:createPcm(decoder.outputFormat).also{pcm=it}
                                val buffer=requireNotNull(decoder.getOutputBuffer(out)).duplicate()
                                buffer.position(info.offset);buffer.limit(info.offset+info.size)
                                target.append(buffer.slice())
                            }
                            outputDone=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
                        }finally{decoder.releaseOutputBuffer(out,false)}
                    }
                }
            }
        }
        return requireNotNull(pcm).finish()
    }finally{
        pcm?.clear()
        if(started)runCatching{codec?.stop()}
        runCatching{codec?.release()}
        extractor.release()
    }
}
