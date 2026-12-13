package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroVideoPairTest{
    private val mp4=NeroVideoCandidate("picture",720,true,true)
    private val webm=NeroVideoCandidate("webm",480,true,false)
    private val muxed=NeroVideoCandidate("combined",360,false,true)
    private val audio=NeroVideoAudioCandidate("sound",128,true)
    @Test fun separatedStreamsWorkWithoutMuxedMp4(){
        assertEquals(NeroVideoPair("picture","sound"),neroChooseVideoPair(listOf(mp4),listOf(audio),0))
    }
    @Test fun webmWithinQualityLimit(){
        assertEquals(NeroVideoPair("webm","sound"),neroChooseVideoPair(listOf(mp4,webm),listOf(audio),480))
    }
    @Test fun combinedStreamKeepsItsOwnSound(){
        assertEquals(NeroVideoPair("combined","combined"),neroChooseVideoPair(listOf(muxed,mp4),emptyList(),0))
    }
    @Test fun missingPictureOrSoundDoesNotPretendToPlay(){
        assertNull(neroChooseVideoPair(emptyList(),listOf(audio),0))
        assertNull(neroChooseVideoPair(listOf(mp4),emptyList(),0))
        assertNull(neroChooseVideoPair(listOf(mp4),listOf(audio),360))
    }
    @Test fun autoQualityDoesNotExceed720(){
        val hd=NeroVideoCandidate("hd",1080,true,true)
        assertEquals(NeroVideoPair("picture","sound"),neroChooseVideoPair(listOf(hd,mp4),listOf(audio),0))
        assertEquals(NeroVideoPair("hd","sound"),neroChooseVideoPair(listOf(hd,mp4),listOf(audio),1080))
    }
}
