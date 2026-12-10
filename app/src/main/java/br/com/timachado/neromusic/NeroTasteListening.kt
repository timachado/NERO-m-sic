package br.com.timachado.neromusic

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

private const val TASTE_WINDOW=30L
private const val TASTE_MAX_ROWS=1500
internal fun neroHomeListeningTracks(entries:List<ReplayEntry>,today:Long):List<ReplayTrack> =
    replayTracks(entries.filter{recommendationId(it.id)!=null&&it.millis in 1..86400000L},today,TASTE_WINDOW.toInt())
        .filter{it.millis>=15000L}
internal fun neroHomeArtistSeeds(listening:List<ReplayTrack>,dna:NeroMusicalDna):List<String>{
    val observed=listening.filter{it.artist.isNotBlank()}.groupBy{nativeArtistKey(it.artist)}.values
        .sortedByDescending{group->group.sumOf{it.millis}}.map{it.first().artist}
    return (observed.take(3)+dna.artists.map{it.name}).map(NeroFollowedArtists::clean)
        .filter{it.length>=3&&nativeArtistKey(it) !in setOf("unknown","unknown artist","artista desconhecido")}
        .distinctBy(::nativeArtistKey).take(4)
}

internal object NeroTasteListening{
    private val change=MutableStateFlow(0L)
    val changes:StateFlow<Long> = change
    @Volatile var generation=0L
        private set
    private fun active(uid:String)=NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==uid
    private fun prefs(context:Context,uid:String)=context.getSharedPreferences("nero_taste_listening_"+NeroAccountLibraryStore.fileName(uid),Context.MODE_PRIVATE)
    fun allowed(context:Context,uid:String):Boolean=active(uid)&&dnaPrefs(context,uid).getBoolean("include_history",false)&&NeroLocalRecent.enabled(context,uid)&&NeroReplay.enabled(context)
    fun recordingOwner(context:Context):String?=NeroSupabase.activeUid.value?.takeIf{allowed(context,it)}
    @Synchronized fun clear(context:Context,uid:String){
        if(!active(uid))return
        generation++;prefs(context,uid).edit().clear().apply();change.value++
    }
    @Synchronized fun read(context:Context,uid:String):List<ReplayEntry>{
        if(!allowed(context,uid))return emptyList()
        val today=NeroReplay.today()
        val rows=prefs(context,uid).all.mapNotNull{(key,value)->
            if(!key.startsWith("r:")||value !is String)return@mapNotNull null
            runCatching{val j=JSONObject(value);ReplayEntry(j.getLong("day"),j.getString("id"),j.getString("title"),j.getString("artist"),j.getLong("ms"))}.getOrNull()
                ?.takeIf{it.day in today-TASTE_WINDOW+1..today&&it.millis in 1..86400000L&&recommendationId(it.id)!=null}
        }
        return if(allowed(context,uid))rows else emptyList()
    }
    // These derived snapshots live in the same account history prefs, so clear()
    // removes them along with the listening data. No extra collection or sync.
    @Synchronized fun homeSnapshot(context:Context,uid:String,day:Long):NeroHomeListeningSnapshot{
        if(!allowed(context,uid))return NeroHomeListeningSnapshot(emptyList(),null)
        val rows=read(context,uid)
        val tracks=neroHomeListeningTracks(rows,day)
        val p=prefs(context,uid)
        val week=neroAdaptiveWeek(day)
        val daily=runCatching{JSONObject(p.getString("adaptive_daily_v1",null)?: "{}")}.getOrNull()
        val cached=runCatching{
            daily?.takeIf{it.optLong("day",Long.MIN_VALUE)==day}?.let{neroReadAdaptiveScores(it.getJSONObject("scores"))}
        }.getOrNull()
        // Bootstrap only after real, nontrivial listening; don't lock an empty profile.
        val current=cached?:neroAdaptiveScores(rows,day)
        if(current.artists.isEmpty()||tracks.sumOf{it.millis}<60000L)return NeroHomeListeningSnapshot(tracks,null)
        val savedWeek=runCatching{JSONObject(p.getString("adaptive_week_v1",null)?:"{}")}.getOrNull()
        val anchor=runCatching{
            savedWeek?.takeIf{it.optLong("week",Long.MIN_VALUE)==week}?.let{neroReadAdaptiveScores(it.getJSONObject("scores"))}
        }.getOrNull()
        val weekly=anchor?:neroAdaptiveScores(rows,week-1L)
        if(!allowed(context,uid))return NeroHomeListeningSnapshot(emptyList(),null)
        if(cached==null||anchor==null){
            val edit=p.edit()
            if(cached==null)edit.putString("adaptive_daily_v1",JSONObject().put("day",day).put("scores",neroAdaptiveScoresJson(current)).toString())
            if(anchor==null)edit.putString("adaptive_week_v1",JSONObject().put("week",week).put("scores",neroAdaptiveScoresJson(weekly)).toString())
            edit.apply()
        }
        return NeroHomeListeningSnapshot(tracks,neroAdaptiveProfile(day,current,weekly))
    }
    @Synchronized fun add(context:Context,uid:String,mediaId:String,title:String,artist:String,ms:Long){
        if(!allowed(context,uid)||ms !in 1..6000L||title.isBlank()||artist.isBlank())return
        val id=recommendationId(mediaId)?:return
        val today=NeroReplay.today()
        val p=prefs(context,uid);val key="r:"+today+":"+id
        val edit=p.edit()
        if(!p.contains(key)){
            val rows=p.all.keys.filter{it.startsWith("r:")}
            val valid=rows.filter{it.substringAfter("r:").substringBefore(':').toLongOrNull()?.let{day->day in today-TASTE_WINDOW+1..today}==true}
            (rows-valid.toSet()).forEach{edit.remove(it)}
            if(valid.size>=TASTE_MAX_ROWS)valid.sortedBy{it.substringAfter("r:").substringBefore(':').toLongOrNull()?:0L}
                .take(valid.size-TASTE_MAX_ROWS+1).forEach{edit.remove(it)}
        }
        val old=runCatching{JSONObject(p.getString(key,null)?:"{}").optLong("ms")}.getOrDefault(0L).coerceIn(0L,86400000L)
        val data=JSONObject().put("day",today).put("id",id).put("title",title.take(200)).put("artist",artist.take(180)).put("ms",(old+ms).coerceAtMost(86400000L))
        if(allowed(context,uid)){
            edit.putString(key,data.toString()).apply()
            // Refresh displayed ranking once per 30 seconds of a recording, not every sample.
            if(old==0L||old/30000!=(old+ms)/30000)change.value++
        }
    }
}
