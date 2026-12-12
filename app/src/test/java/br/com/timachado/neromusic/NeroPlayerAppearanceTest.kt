package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroPlayerAppearanceTest{
    @Test fun unverifiedOrUnknownFallsBack(){
        assertEquals(NeroPlayerTheme.AURORA,effectivePlayerTheme("VIOLET",false))
        assertEquals(NeroPlayerTheme.AURORA,effectivePlayerTheme("invalid",true))
        assertEquals(NeroPlayerTheme.AURORA,effectivePlayerTheme(null,true))
    }
    @Test fun verifiedThemesPreservePreference(){
        NeroPlayerTheme.entries.forEach{assertEquals(it,effectivePlayerTheme(it.name,true))}
    }
    @Test fun cafeRequiresVerifiedPremium(){
        assertEquals(NeroPlayerTheme.CAFE,effectivePlayerTheme("CAFE",true))
        assertEquals(NeroPlayerTheme.AURORA,effectivePlayerTheme("CAFE",false))
        assertTrue(NeroPlayerTheme.entries.map{it.name}.containsAll(listOf("AURORA","OCEAN","VIOLET","GOLD","CAFE","RUBY","ICE")))
        assertEquals(18,NeroPlayerTheme.entries.size)
        NeroPlayerTheme.entries.filter{!it.free}.forEach{
            assertEquals(NeroPlayerTheme.AURORA,effectivePlayerTheme(it.name,false))
        }
    }
    @Test fun defaultColorsPreserveOriginalPlayer(){
        assertEquals(0xFF39FF14,NeroPlayerTheme.AURORA.primary)
        assertEquals(0xFF00E5FF,NeroPlayerTheme.AURORA.secondary)
        assertEquals(0xFF17262D,NeroPlayerTheme.AURORA.panel)
    }
    @Test fun freeThemesRemainAvailableWithoutPremium(){
        assertEquals(setOf("AURORA","PHANTOM","SUNSET"),NeroPlayerTheme.entries.filter{it.free}.map{it.name}.toSet())
        NeroPlayerTheme.entries.filter{it.free}.forEach{assertEquals(it,effectivePlayerTheme(it.name,false))}
        assertEquals(NeroPlayerTheme.AURORA,effectivePlayerTheme("CUSTOM",false))
        assertEquals(NeroPlayerTheme.AURORA,effectivePlayerTheme("CHAMELEON",false))
    }
    @Test fun obsidianIsDistinctFromMidnightGoldAndScopeWorks(){
        assertEquals(0xFF000000,NeroPlayerTheme.OBSIDIAN.background)
        assertEquals(0xFFD4AF37,NeroPlayerTheme.OBSIDIAN.primary)
        assertNotEquals(NeroPlayerTheme.GOLD.background,NeroPlayerTheme.OBSIDIAN.background)
        assertEquals(NeroPlayerTheme.AURORA,NeroStudioSettings(NeroPlayerTheme.OBSIDIAN,global=false).globalTheme)
        assertEquals(NeroPlayerTheme.AURORA,NeroStudioSettings(NeroPlayerTheme.CHAMELEON).globalTheme)
    }
    @Test fun ecoDisablesOnlyEffectsAndFavoritesAreFiltered(){
        val eco=NeroStudioSettings(NeroPlayerTheme.OBSIDIAN,eco=true)
        assertFalse(eco.showAtmosphere);assertFalse(eco.showBars)
        assertEquals(NeroPlayerTheme.OBSIDIAN,eco.globalTheme)
        assertEquals(listOf(NeroPlayerTheme.OBSIDIAN),neroStudioThemes(NeroStudioCategory.FAVORITES,setOf("OBSIDIAN","INVALID")))
        assertEquals(0xFFD4AF37,neroStudioColor(0L,0xFFD4AF37))
        assertEquals(0xFF00E5FF,neroStudioColor(0xFF00E5FF,0xFFD4AF37))
    }
}
