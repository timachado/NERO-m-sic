package br.com.timachado.neromusic

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale

internal const val MAX_LYRICS_BYTES=256*1024

// Accept only valid Unicode text, never lossy decoding of binary data.
internal fun validLyricText(text:String):Boolean{
    if(text.isBlank()||text.length>MAX_LYRICS_BYTES)return false
    if(text.any{it=='\uFFFD'||(Character.isISOControl(it)&&it!='\n'&&it!='\r'&&it!='\t')})return false
    val first=text.removePrefix("\uFEFF").trimStart()
    if(first.startsWith("%PDF-")||first.startsWith("GIF87a")||first.startsWith("GIF89a")||
        first.startsWith("RIFF")&&first.length>=12&&first.substring(8,12) in setOf("WAVE","WEBP","AVI "))return false
    return text.any{it.isLetterOrDigit()}&&text.toByteArray(Charsets.UTF_8).size<=MAX_LYRICS_BYTES
}
internal fun decodeLyricText(bytes:ByteArray):String{
    require(bytes.isNotEmpty()&&bytes.size<=MAX_LYRICS_BYTES)
    val text=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    require(validLyricText(text))
    return text
}
internal fun readLyricBytes(input:InputStream):ByteArray{
    val out=ByteArrayOutputStream()
    val buffer=ByteArray(8192)
    while(true){
        val n=input.read(buffer)
        if(n<0)break
        if(n==0)continue
        require(out.size()+n<=MAX_LYRICS_BYTES)
        out.write(buffer,0,n)
    }
    return out.toByteArray()
}
internal fun acceptedLyricDocument(name:String?,mime:String?):Boolean{
    val extension=name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
    if(extension.isNotEmpty()&&extension !in setOf("txt","lrc"))return false
    val type=mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    val supported=type in setOf("text/plain","text/lrc","text/x-lrc","application/lrc","application/x-lrc","application/x-subrip")
    return supported || (extension in setOf("txt","lrc")&&(type==null||type=="application/octet-stream"||type=="text/*"))
}
internal val LYRIC_DOCUMENT_TYPES=arrayOf("text/plain","text/lrc","text/x-lrc","application/lrc","application/x-lrc","application/octet-stream")
