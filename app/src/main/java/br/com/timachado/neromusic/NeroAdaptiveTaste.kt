package br.com.timachado.neromusic

import org.json.JSONObject

internal data class NeroAdaptiveScores(val artists:Map<String,Double>,val styles:Map<String,Double>)
internal data class NeroAdaptiveProfile(val day:Long,val week:Long,val artists:List<String>,val styles:List<String>)
internal data class NeroHomeListeningSnapshot(val tracks:List<ReplayTrack>,val profile:NeroAdaptiveProfile?)
internal fun neroAdaptiveWeek(day:Long):Long=day-Math.floorMod(day+3L,7L)

// Normalize each occupied age band by actual listening time. Empty bands
// contribute nothing; the remaining weights are renormalized. No invented plays.
internal fun neroAdaptiveScores(entries:List<ReplayEntry>,day:Long):NeroAdaptiveScores{
    val valid=entries.filter{it.day in day-29..day&&it.millis in 15000L..86400000L&&recommendationId(it.id)!=null&&nativeArtistKey(it.artist).length>=3&&nativeArtistKey(it.artist) !in setOf("unknown","unknown artist","artista desconhecido")}
    val bands=listOf(0L..6L to .50,7L..14L to .30,15L..29L to .20)
    val artists=linkedMapOf<String,Double>()
    val labels=linkedMapOf<String,String>()
    val styles=linkedMapOf<String,Double>()
    val active=bands.filter{(ages,_)->valid.any{day-it.day in ages}}
    val denominator=active.sumOf{it.second}
    if(denominator<=0.0)return NeroAdaptiveScores(emptyMap(),emptyMap())
    for((ages,weight) in active){
        val rows=valid.filter{day-it.day in ages}
        val total=rows.sumOf{it.millis}.toDouble()
        for(row in rows){
            val name=NeroFollowedArtists.clean(row.artist)
            val key=nativeArtistKey(name)
            if(key.isBlank())continue
            val share=weight/denominator*row.millis/total
            labels[key]=name
            artists[key]=(artists[key]?:0.0)+share
            val genres=neroContinuityGenres(name)
            for(genre in genres)styles[genre.label]=(styles[genre.label]?:0.0)+share/genres.size
        }
    }
    return NeroAdaptiveScores(artists.mapKeys{labels.getValue(it.key)},styles)
}
internal fun neroAdaptiveProfile(day:Long,daily:NeroAdaptiveScores,weekly:NeroAdaptiveScores):NeroAdaptiveProfile{
    fun rank(current:Map<String,Double>,baseline:Map<String,Double>,key:(String)->String,limit:Int):List<String>{
        val anchor=baseline.entries.associate{key(it.key) to it.value}
        // Baseline may stabilize genuine current evidence, never revive absent evidence.
        return current.entries.sortedWith(compareByDescending<Map.Entry<String,Double>>{.8*it.value+.2*(anchor[key(it.key)]?:0.0)}.thenBy{key(it.key)}).take(limit).map{it.key}
    }
    return NeroAdaptiveProfile(day,neroAdaptiveWeek(day),rank(daily.artists,weekly.artists,::nativeArtistKey,6),rank(daily.styles,weekly.styles,::genreKey,4))
}
internal fun neroAdaptiveHomeArtists(profile:NeroAdaptiveProfile?,dna:NeroMusicalDna):List<String> =
    (profile?.artists.orEmpty().take(3)+dna.artists.map{it.name}+profile?.artists.orEmpty().drop(3)).distinctBy(::nativeArtistKey).take(4)
internal fun neroAdaptiveHomeStyles(profile:NeroAdaptiveProfile?,dna:NeroMusicalDna):List<String> =
    (profile?.styles.orEmpty()+dna.styles).distinct().take(4)
internal fun neroAdaptiveScoresJson(scores:NeroAdaptiveScores):JSONObject =
    JSONObject().put("artists",JSONObject(scores.artists)).put("styles",JSONObject(scores.styles))
internal fun neroReadAdaptiveScores(json:JSONObject):NeroAdaptiveScores{
    fun read(name:String):Map<String,Double>{
        val obj=json.getJSONObject(name)
        return obj.keys().asSequence().take(1500).mapNotNull{key->
            val value=obj.optDouble(key,Double.NaN)
            if(key.isNotBlank()&&value.isFinite()&&value in 0.0..1.000001)key to value.coerceAtMost(1.0) else null
        }.toMap()
    }
    return NeroAdaptiveScores(read("artists"),read("styles"))
}
