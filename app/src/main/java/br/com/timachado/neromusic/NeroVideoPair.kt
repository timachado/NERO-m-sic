package br.com.timachado.neromusic
internal data class NeroVideoCandidate(val address:String,val height:Int,val videoOnly:Boolean,val mp4:Boolean)
internal data class NeroVideoAudioCandidate(val address:String,val bitrate:Int,val m4a:Boolean)
internal data class NeroVideoPair(val video:String,val audio:String)

internal fun neroChooseVideoPair(video:List<NeroVideoCandidate>,audio:List<NeroVideoAudioCandidate>,quality:Int):NeroVideoPair?{
    val cap=if(quality==0)720 else quality
    if(cap !in setOf(360,480,720,1080))return null
    val sound=audio.filter{it.address.isNotBlank()}.maxWithOrNull(compareBy<NeroVideoAudioCandidate>{it.m4a}.thenBy{it.bitrate})
    val picture=video.filter{it.address.isNotBlank()&&it.height in 1..cap&&(!it.videoOnly||sound!=null)}
        .maxWithOrNull(compareBy<NeroVideoCandidate>{it.height}.thenBy{it.mp4}.thenBy{it.videoOnly})?:return null
    return NeroVideoPair(picture.address,if(picture.videoOnly)sound!!.address else picture.address)
}
