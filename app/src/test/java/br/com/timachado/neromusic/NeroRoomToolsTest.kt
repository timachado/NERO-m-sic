package br.com.timachado.neromusic

import org.junit.Assert.*
import org.junit.Test

class NeroRoomToolsTest {
    private val code="1234567890abcdef1234567890abcdef"
    private val a=TogetherSong(NativeMusicHit("00000000001","Coração","Péricles",0),2,false)
    private val b=TogetherSong(NativeMusicHit("00000000002","Praia","Banda",0),4,true)
    private val c=TogetherSong(NativeMusicHit("00000000003","Noite","Outra",0),4,false)
    private val queue=listOf(a,b,c)
    @Test fun invitation(){
        assertEquals(code,togetherInviteCode(code.uppercase()))
        assertEquals(code,togetherInviteCode(togetherInvite(code)))
        assertNull(togetherInviteCode(togetherInvite(code)+"\nCódigo NERO: "+code))
        assertNull(togetherInviteCode("https://example.org/"+code))
        assertNull(togetherInviteCode("Código NERO: "+code+"a"))
    }
    @Test fun votesAndSearch(){
        assertEquals(listOf(a),togetherQueueFilter(queue,false,"pericles coracao"))
        assertEquals(listOf(b),togetherQueueFilter(queue,true,""))
        assertTrue(togetherQueueFilter(queue,true,"coracao").isEmpty())
        assertEquals(queue,togetherQueueFilter(queue,false," "))
    }
    @Test fun avoidRepeatsAndRespectServerOrder(){
        assertEquals(b,togetherNext(queue,emptySet(),null))
        assertEquals(c,togetherNext(queue,emptySet(),b.hit.id))
        assertEquals(a,togetherNext(queue,setOf(b.hit.id),c.hit.id))
        assertNull(togetherNext(queue,queue.map{it.hit.id}.toSet(),null))
    }
}
