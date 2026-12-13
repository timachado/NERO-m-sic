package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroDirectClipTest{
    private val original=NativeMusicHit("abcdefghijk","Minha música","Artista - Topic",180L)
    private val exact=NativeMusicHit("abcdefghijl","Minha música","Artista",183L)
    @Test fun exactUniqueClipStartsAutomatically(){assertEquals(exact,neroDirectClip(original,listOf(exact)))}
    @Test fun ambiguousOrWrongVersionsKeepOriginal(){
        assertEquals(original,neroDirectClip(original,listOf(exact,exact.copy(id="abcdefghijm"))))
        assertEquals(original,neroDirectClip(original,listOf(exact.copy(title="Minha música ao vivo"))))
        assertEquals(original,neroDirectClip(original,listOf(exact.copy(duration=240L))))
        assertEquals(original,neroDirectClip(original,emptyList()))
    }
    @Test fun originalVideoIdHasPriority(){assertEquals(original,neroDirectClip(original,listOf(exact,original)))}
}
