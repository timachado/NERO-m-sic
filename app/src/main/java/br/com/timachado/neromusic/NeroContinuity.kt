package br.com.timachado.neromusic

// Genre compatibility inferred from the curated catalog, not per-recording audio analysis.
private fun continuityArtistKey(value:String)=genreKey(value).removeSuffix(" topic").removeSuffix(" oficial").removeSuffix(" official").trim()
private fun exactContinuityGenres(artist:String):List<NeroGenre>{
    val key=continuityArtistKey(artist)
    if(key.isBlank())return emptyList()
    return neroGenres.filter{genre->genre.artists.any{continuityArtistKey(it)==key}}
}
// Match intact duo/group names first. For explicit multi-artist credits, require
// agreement across known credits; unknown collaborators cannot override evidence.
// Never classify by an MC/DJ prefix, a title substring, or an arbitrary search query.
internal fun neroContinuityGenres(artist:String):List<NeroGenre>{
    val exact=exactContinuityGenres(artist)
    if(exact.isNotEmpty())return exact
    val parts=artist.split(Regex("[,;&·•/]|\\s+(?:feat\\.?|ft\\.?|with|and|e)\\s+",RegexOption.IGNORE_CASE))
    if(parts.size<2)return emptyList()
    val known=parts.map{exactContinuityGenres(it)}.filter{it.isNotEmpty()}
    if(known.isEmpty())return emptyList()
    return known.drop(1).fold(known.first()){common,next->common.filter{it in next}}
}
internal data class NeroContinuity(val genres:List<NeroGenre>){
    fun accepts(hit:NativeMusicHit):Boolean=genres.isNotEmpty()&&genres.all{it in neroContinuityGenres(hit.artist)}
    val genreLabel:String? get()=genres.singleOrNull()?.label
}
internal fun neroContinuity(seed:NativeMusicHit,selectedGenre:String?=null):NeroContinuity{
    val matching=neroContinuityGenres(seed.artist)
    val selected=selectedGenre?.let(::genreForQuery)?.takeIf{it in matching}
    return NeroContinuity(if(selected!=null)listOf(selected)else matching)
}
internal fun neroContinuityQueries(seed:NativeMusicHit,profile:NeroContinuity):List<String>{
    if(profile.genres.isEmpty())return emptyList()
    val names=profile.genres.first().artists.filter{artist->profile.genres.all{it in neroContinuityGenres(artist)}}
    val credits=seed.artist.split(Regex("[,;&·•/]|\\s+(?:feat\\.?|ft\\.?|with|and|e)\\s+",RegexOption.IGNORE_CASE))
    val own=if(exactContinuityGenres(seed.artist).isNotEmpty())listOf(seed.artist)else credits.filter{credit->profile.genres.all{it in exactContinuityGenres(credit)}}
    return (own.map{it.removeSuffix(" - Topic").trim()}+names).filter{it.length in 3..100}.distinctBy(::nativeArtistKey).take(4)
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
