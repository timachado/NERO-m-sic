package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroAdaptiveTasteTest{
    private fun row(day:Long,id:String,artist:String,ms:Long=60000)=ReplayEntry(day,id,"Faixa",artist,ms)
    @Test fun ageBandsHaveProposedWeightsDespiteUnequalDurations(){
        val scores=neroAdaptiveScores(listOf(row(100,"abcdefghijk","MC Hariel"),row(90,"abcdefghijl","Ferrugem",600000),row(80,"abcdefghijm","Queen",900000),row(69,"abcdefghijn","Roberta Miranda")),100)
        assertEquals(.50,scores.styles.getValue("Funk"),.00001)
        assertEquals(.30,scores.styles.getValue("Pagode"),.00001)
        assertEquals(.20,scores.styles.getValue("Rock"),.00001)
        assertFalse(scores.styles.containsKey("Sertanejo"))
    }
    @Test fun emptyBandsRenormalizeAndUnknownGenreIsNotInvented(){
        val scores=neroAdaptiveScores(listOf(row(100,"abcdefghijk","MC Hariel"),row(100,"abcdefghijl","Artista novo"),row(100,"abcdefghijm","Queen",5000)),100)
        assertEquals(.5,scores.styles.getValue("Funk"),.00001)
        assertEquals(1.0,scores.artists.values.sum(),.00001)
        assertFalse(scores.styles.containsKey("Rock"))
    }
    @Test fun weeklyAnchorStabilizesCloseScoresWithoutRevivingAbsentArtist(){
        val daily=NeroAdaptiveScores(mapOf("MC Hariel" to .51,"Ferrugem" to .49),mapOf("Funk" to .51,"Pagode" to .49))
        val weekly=NeroAdaptiveScores(mapOf("Ferrugem" to .8,"Queen" to .2),mapOf("Pagode" to .8,"Rock" to .2))
        val profile=neroAdaptiveProfile(100,daily,weekly)
        assertEquals(listOf("Ferrugem","MC Hariel"),profile.artists)
        assertEquals(listOf("Pagode","Funk"),profile.styles)
        assertEquals(4L,neroAdaptiveWeek(4L))
        assertEquals(4L,neroAdaptiveWeek(10L))
        assertEquals(11L,neroAdaptiveWeek(11L))
    }
    @Test fun explicitLibraryStillContributesWithoutListeningPermission(){
        val dna=musicalDna(listOf("Queen"),emptyList(),emptyList(),false)
        assertEquals(listOf("Queen"),neroAdaptiveHomeArtists(null,dna))
        assertEquals(listOf("Rock"),neroAdaptiveHomeStyles(null,dna))
    }
}
