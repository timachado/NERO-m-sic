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
    @Test fun matchesVerifiedArtistAliasAndAccents(){
        val row=LyricsMatch("Deixa Acontecer","Revelação",246.13,"[00:01]verso fictício",true)
        assertEquals(row,chooseLyrics("Deixa Acontecer","Grupo Revelacao - Topic",246,listOf(row)))
        assertNull(chooseLyrics("Deixa Acontecer (Ao Vivo)","Grupo Revelação",246,listOf(row)))
        assertNull(chooseLyrics("Deixa Acontecer","Grupo Revelação",260,listOf(row)))
    }
    @Test fun ignoresOnlyVideoLabels(){
        val row=LyricsMatch("Faixa","Artista",180.0,"[00:01]verso fictício",true)
        assertEquals(row,chooseLyrics("Faixa (Vídeo Oficial)","Artista",180,listOf(row)))
        assertNull(chooseLyrics("Faixa (Ao Vivo)","Artista",180,listOf(row)))
        assertNull(chooseLyrics("Faixa (Remix)","Artista",180,listOf(row)))
    }
    @Test fun plainFallbackRequiresAgreementAndNeverInventsTiming(){
        val first=LyricsMatch("Faixa","Artista",180.0,"verso fictício",false)
        val second=first.copy(seconds=190.0)
        assertEquals(first,choosePlainLyrics("Faixa","Artista",listOf(first,second)))
        assertNull(choosePlainLyrics("Faixa","Artista",listOf(first)))
        assertNull(choosePlainLyrics("Faixa","Artista",listOf(first,second.copy(text="outro verso"))))
        assertNull(choosePlainLyrics("Faixa (Ao Vivo)","Artista",listOf(first,second)))
        assertNull(choosePlainLyrics("Faixa","Artista",listOf(first.copy(text="[00:01]verso fictício"),second)))
    }
    @Test fun requiresKnownDuration(){assertNull(chooseLyrics("Faixa","Artista",0,emptyList()))}
}
