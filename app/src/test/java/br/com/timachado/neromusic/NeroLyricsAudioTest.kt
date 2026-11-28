package br.com.timachado.neromusic

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class NeroLyricsAudioTest{
    @Test fun stereoMixAndDownsample(){
        val pcm=NeroLyricsPcm(32000,2)
        try{
            val input=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            input.putShort(1000.toShort()).putShort(3000.toShort()).putShort(3000.toShort()).putShort(5000.toShort())
            input.flip();pcm.append(input)
            val wav=pcm.finish()
            assertEquals(46,wav.size)
            assertEquals("RIFF",String(wav,0,4,Charsets.US_ASCII))
            val header=ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(16000,header.getInt(24))
            assertEquals(1,header.getShort(22).toInt())
            assertEquals(2,header.getInt(40))
            assertEquals(3000,header.getShort(44).toInt())
        }finally{pcm.clear()}
    }
    @Test fun upsampleLowRate(){
        val pcm=NeroLyricsPcm(8000,1)
        try{
            val input=ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(123.toShort())
            input.flip();pcm.append(input)
            val out=ByteBuffer.wrap(pcm.finish()).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(4,out.getInt(40))
            assertEquals(123,out.getShort(44).toInt())
            assertEquals(123,out.getShort(46).toInt())
        }finally{pcm.clear()}
    }
    @Test(expected=IllegalArgumentException::class) fun malformedFrameRejected(){
        val pcm=NeroLyricsPcm(16000,2)
        try{pcm.append(ByteBuffer.allocate(3))}finally{pcm.clear()}
    }
}
