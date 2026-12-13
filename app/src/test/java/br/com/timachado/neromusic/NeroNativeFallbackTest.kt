package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroNativeFallbackTest{
    @Test fun missingCombinedCanTrySeparatedOnce(){
        assertTrue(neroNativeSplitFallbackAllowed(true,false,true))
        assertFalse(neroNativeSplitFallbackAllowed(true,true,true))
        assertFalse(neroNativeSplitFallbackAllowed(false,false,true))
        assertFalse(neroNativeSplitFallbackAllowed(true,false,false))
    }
}
