package br.com.timachado.neromusic
import org.junit.Assert.*
import org.junit.Test
class NeroVideoRetryBudgetTest{
    private val selection=NeroVideoSelection("youtube:abcdefghijk",0,0)
    @Test fun forbiddenAllowsOnlyOneNormalRetry(){
        val b=NeroVideoRetryBudget()
        assertTrue(b.tryUse(selection,403,true))
        b.select(selection)
        assertFalse(b.tryUse(selection,403,true))
    }
    @Test fun pausedAndOtherErrorsDoNotRetry(){
        val b=NeroVideoRetryBudget()
        assertFalse(b.tryUse(selection,403,false))
        assertFalse(b.tryUse(selection,401,true))
        assertFalse(b.tryUse(selection,404,true))
        assertFalse(b.tryUse(selection,null,true))
        assertTrue(b.tryUse(selection,403,true))
    }
    @Test fun newSelectionResetsBudget(){
        val b=NeroVideoRetryBudget()
        assertTrue(b.tryUse(selection,403,true))
        assertTrue(b.tryUse(selection.copy(quality=360),403,true))
        b.select(null)
        assertTrue(b.tryUse(selection,403,true))
    }
}
