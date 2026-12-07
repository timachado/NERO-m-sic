package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroHomeTasteTest{
    @Test fun durationRankingUsesRecentActualListening(){
        val rows=listOf(ReplayEntry(100,"youtube:abcdefghijk","A","Ferrugem",20000),ReplayEntry(99,"abcdefghijl","B","Dilsinho",70000),ReplayEntry(100,"abcdefghijl","B","Dilsinho",20000),ReplayEntry(65,"abcdefghijm","Old","Queen",999999),ReplayEntry(100,"abcdefghijn","Skip","Queen",5000))
        val listening=neroHomeListeningTracks(rows,100)
        assertEquals(listOf("Dilsinho","Ferrugem"),listening.map{it.artist})
        val dna=musicalDna(listOf("Queen"),emptyList(),emptyList(),false)
        assertEquals(listOf("Dilsinho","Ferrugem","Queen"),neroHomeArtistSeeds(listening,dna))
    }
    @Test fun recommendationsRespectTasteAndHiddenSavedIds(){
        val tracks=listOf(NativeMusicHit("abcdefghijk","A","Dilsinho",60),NativeMusicHit("abcdefghijl","B","Queen",60),NativeMusicHit("abcdefghijm","C","Dilsinho",60),NativeMusicHit("abcdefghijn","D","Dilsinho",60))
        assertEquals(listOf("abcdefghijn"),neroHomeRecommendations(listOf(tracks),listOf("Dilsinho"),setOf("abcdefghijk"),setOf("abcdefghijm")).map{it.id})
    }
}
