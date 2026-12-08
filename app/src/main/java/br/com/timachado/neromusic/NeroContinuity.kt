package br.com.timachado.neromusic

// Genre compatibility inferred from the curated catalog, not per-recording audio analysis.
internal data class NeroContinuity(val genres:List<NeroGenre>){
    fun accepts(hit:NativeMusicHit):Boolean=genres.isNotEmpty()&&genres.all{it.matchesArtist(hit.artist)}
    val genreLabel:String? get()=genres.singleOrNull()?.label
}
internal fun neroContinuity(seed:NativeMusicHit,selectedGenre:String?=null):NeroContinuity{
    val matching=neroGenres.filter{it.matchesArtist(seed.artist)}
    val selected=selectedGenre?.let(::genreForQuery)?.takeIf{it in matching}
    return NeroContinuity(if(selected!=null)listOf(selected)else matching)
}
internal fun neroContinuityQueries(seed:NativeMusicHit,profile:NeroContinuity):List<String>{
    if(profile.genres.isEmpty())return emptyList()
    val names=profile.genres.first().artists.filter{artist->profile.genres.all{it.matchesArtist(artist)}}
    return (listOf(seed.artist.removeSuffix(" - Topic").trim())+names).filter{it.length in 3..100}.distinctBy(::nativeArtistKey).take(4)
}
internal fun neroContinuityRank(seed:NativeMusicHit,profile:NeroContinuity,groups:List<List<NativeMusicHit>>,excluded:Set<String>,limit:Int=20):List<NativeMusicHit>{
    val blocked=(excluded+seed.id).mapNotNull(::recommendationId).toSet()
    return interleaveNeroMix(groups.map{rows->rows.filter(profile::accepts)},blocked,emptySet(),limit=limit)
}
// Search results are not an explicitly assembled playlist. Keep the chosen item playable.
internal fun neroContextualSearchQueue(seed:NativeMusicHit,rows:List<NativeMusicHit>,selectedGenre:String?):List<NativeMusicHit>{
    val profile=neroContinuity(seed,selectedGenre)
    return if(profile.genres.isEmpty())listOf(seed)
        else rows.filter{it.id==seed.id||profile.accepts(it)}.distinctBy{it.id}.let{if(it.any{r->r.id==seed.id})it else listOf(seed)+it}
}
