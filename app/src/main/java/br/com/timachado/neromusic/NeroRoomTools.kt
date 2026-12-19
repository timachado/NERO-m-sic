package br.com.timachado.neromusic

internal fun togetherInvite(code:String):String =
    "Vem ouvir música comigo no NERO Together!\nNo NERO Music, abra Início → NERO Together e cole este convite.\nCódigo NERO: "+requireNotNull(togetherCode(code))

internal fun togetherInviteCode(input:String):String? {
    if(input.length>512)return null
    togetherCode(input)?.let{return it}
    val marker="Código NERO:"
    val lines=input.lineSequence().map{it.trim()}.filter{it.startsWith(marker)}.toList()
    val line=lines.singleOrNull()?:return null
    val code=togetherCode(line.removePrefix(marker))?:return null
    return code.takeIf{Regex("[a-fA-F0-9]{32}").findAll(input).count()==1}
}

internal fun togetherQueueFilter(songs:List<TogetherSong>,mine:Boolean,query:String):List<TogetherSong>{
    val terms=genreKey(query).split(' ').filter{it.isNotBlank()}
    return songs.filter { row ->
        (!mine || row.voted) && (terms.isEmpty() || genreKey(row.hit.title+" "+row.hit.artist).let{key->
            terms.all{key.contains(it)}
        })
    }
}

// The server's queue order breaks ties. Never cycle back without a host selection.
internal fun togetherNext(songs:List<TogetherSong>,played:Set<String>,current:String?):TogetherSong? =
    songs.filterNot{it.hit.id==current || it.hit.id in played}.maxByOrNull{it.votes}
