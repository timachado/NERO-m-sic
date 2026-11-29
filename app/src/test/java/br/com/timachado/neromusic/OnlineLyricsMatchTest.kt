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
    @Test fun fallbackFor181SecondRecordingUsesPlainLyricsOnly(){
        val timed=LyricsMatch("Deixa Acontecer","Grupo Revelação",218.0,"[00:01]verso fictício",true)
        val plain=timed.copy(text="verso fictício",synced=false)
        val longer=plain.copy(seconds=246.0,text="outro verso fictício")
        assertNull(chooseLyrics("Deixa Acontecer","Grupo Revelação",181,listOf(timed,plain,longer)))
        val fallback=choosePlainLyrics("Deixa Acontecer","Grupo Revelação",181,listOf(timed,plain,longer))
        assertEquals(plain,fallback)
        assertFalse(fallback!!.synced)
        assertTrue(parseLyrics(fallback.text).all{it.at==null})
        assertNull(choosePlainLyrics("Deixa Acontecer (Ao Vivo)","Grupo Revelação",181,listOf(plain)))
        assertNull(choosePlainLyrics("Deixa Acontecer","Outro",181,listOf(plain)))
        assertNull(choosePlainLyrics("Deixa Acontecer","Grupo Revelação",181,listOf(timed)))
        assertNull(choosePlainLyrics("Deixa Acontecer","Grupo Revelação",181,listOf(plain.copy(text="[00:01]verso fictício"))))
        assertEquals(plain,choosePlainLyrics("Deixa Acontecer","Grupo Revelação",181,listOf(plain)))
    }
    @Test fun normalizesGuestPlacementForSyncedMatches(){
        val row=LyricsMatch("Faixa","Artista & Convidado",276.0,"[00:01]verso fictício",true)
        assertEquals(row,chooseLyrics("Faixa (feat. Convidado)","Artista",276,listOf(row)))
        assertNull(chooseLyrics("Faixa (feat. Outra)","Artista",276,listOf(row)))
        assertNull(chooseLyrics("Faixa","Artista",276,listOf(row)))
        assertNull(chooseLyrics("Faixa (Ao Vivo) (feat. Convidado)","Artista",276,listOf(row)))
    }
    @Test fun knownGamadinhoAliasUsesRecordingAndGuestChecks(){
        val plain=LyricsMatch("Instinto","Gamadinho",220.0,"verso fictício",false)
        val synced=LyricsMatch("Instinto","Gamadinho, Antônia",276.0,"[00:01]verso fictício",true)
        val title="Chuva de Arroz (Instinto) (feat. Antônia)"
        assertEquals(plain,choosePlainLyrics(title,"Gamadinho",276,listOf(plain)))
        assertEquals(synced,chooseLyrics(title,"Gamadinho",276,listOf(synced)))
        assertNull(chooseLyrics(title,"Gamadinho",276,listOf(synced.copy(seconds=220.0))))
        assertNull(choosePlainLyrics(title,"Gamadinho",276,listOf(plain.copy(artist="Gamadinho & Outro"))))
        assertNull(choosePlainLyrics(title,"Outro",276,listOf(plain)))
    }
    @Test fun doesNotConfuseDuosWithSoloArtists(){
        val row=LyricsMatch("Faixa","Artista & Parceiro",200.0,"verso fictício",false)
        assertNull(choosePlainLyrics("Faixa","Artista",200,listOf(row)))
        assertNull(choosePlainLyrics("Faixa","Artista e Parceiro",200,listOf(row.copy(artist="Artista"))))
    }
    @Test fun retryAfterHonored(){
        assertEquals(12000L,lyricRetryDelayMs("12",0.0))
        assertEquals(15000L,lyricRetryDelayMs("12",0.25))
        assertEquals(60000L,lyricRetryDelayMs(null,0.0))
    }
    @Test fun canonicalizesOnlyExplicitLiveMarkersAndUploaderPrefix(){
        val row=LyricsMatch("Faixa - Ao Vivo","Artista",200.0,"[00:01]verso fictício",true)
        assertEquals(row,chooseLyrics("Artista - Faixa (Live)","Artista",200,listOf(row)))
        assertNull(chooseLyrics("Faixa","Artista",200,listOf(row)))
        assertNull(chooseLyrics("Faixa (Remix)","Artista",200,listOf(row)))
    }
    @Test fun requiresKnownDuration(){assertNull(chooseLyrics("Faixa","Artista",0,emptyList()))}
}
