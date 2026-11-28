package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class OnlineLyricsMatchTest{
    @Test fun rejectsWrongArtistAndVersion(){
        val rows=listOf(LyricsMatch("Faixa","Outro",180.0,"linha",true),LyricsMatch("Faixa (Ao Vivo)","Artista",180.0,"linha",true),LyricsMatch("Faixa","Artista",190.0,"linha",true))
        assertNull(chooseLyrics("Faixa","Artista",180,rows))
    }
    @Test fun prefersSyncedAndNormalizesTopic(){
        val plain=LyricsMatch("Faixa","Artista",180.0,"linha",false)
        val synced=LyricsMatch("Faixa","Artista",181.0,"[00:01]linha",true)
        assertEquals(synced,chooseLyrics("faixa","Artista - Topic",180,listOf(plain,synced)))
    }
    @Test fun rejectsWrongMedleyAndInvalidTiming(){
        val original=LyricsMatch("Faixa","Artista",180.0,"[00:01]linha",true)
        val bogus=LyricsMatch("Pot-pourri: Faixa / Outra","Artista",180.0,"linha sem tempo",true)
        val pastEnd=LyricsMatch("Pot-pourri: Faixa / Outra","Artista",180.0,"[09:00]linha",true)
        assertNull(chooseLyrics("Pot-pourri: Faixa / Outra","Artista",180,listOf(original,bogus,pastEnd)))
    }
    @Test fun plainLyricsStayUnsynchronized(){
        val plain=LyricsMatch("Faixa","Artista",180.0,"Meu verso",false)
        assertEquals(plain,chooseLyrics("Faixa","Artista",180,listOf(plain)))
        assertNull(parseLyrics(plain.text).first().at)
    }
    @Test fun requiresKnownDuration(){assertNull(chooseLyrics("Faixa","Artista",0,emptyList()))}
}
