package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroInAppVideoTest{
    @Test fun clipUsesInternalOfficialPlayerBeforeNativeFailure(){
        assertTrue(neroShouldEnterOfficial(true,true,false))
        assertFalse(neroShouldEnterOfficial(false,true,false))
        assertFalse(neroShouldEnterOfficial(true,false,false))
        assertFalse(neroShouldEnterOfficial(true,true,true))
    }
}
