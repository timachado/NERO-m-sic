package br.com.timachado.neromusic

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.text.Normalizer
import kotlin.math.abs

internal class LyricsAuthException:Exception()
internal class LyricsRateLimitException:Exception()
internal fun lyricRetryDelayMs(header:String?,jitter:Double):Long{
    val seconds=header?.trim()?.toLongOrNull()?.coerceIn(1L,86400L)?:60L
    return (seconds*1000L*(1.0+jitter.coerceIn(0.0,0.3))).toLong()
}
internal data class LyricsMatch(val title:String,val artist:String,val seconds:Double,val text:String,val synced:Boolean)
internal fun lyricsName(value:String):String=Normalizer.normalize(value.trim(),Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"),"").replace(Regex(" - Topic$",RegexOption.IGNORE_CASE),"")
    .replace(Regex("\\s+")," ").trim().lowercase(Locale.ROOT)
// Strip only non-musical video labels. Keep live, remix, acoustic and medley labels.
internal fun lyricTitleKey(value:String):String=lyricsName(value)
    .replace(Regex("""\s*(?:[-–]\s*)?(?:\((?:official music video|official video|video oficial|clipe oficial|official audio|audio oficial|pseudo video)\)|\[(?:official music video|official video|video oficial|clipe oficial|official audio|audio oficial|pseudo video)\]|[-–]\s*(?:official music video|official video|video oficial|clipe oficial|official audio|audio oficial|pseudo video))$"""),"").trim()
internal fun lyricArtistKey(value:String):String=when(val key=lyricsName(value)){
    "grupo revelacao","revelacao"->"grupo revelacao"
    else->key
}
private val guestSuffix=Regex("""\s*[\[(](?:feat\.?|ft\.?|part\.?|participacao de|featuring)\s+([^\])]+)[\])]\s*$""")
private val artistCredit=Regex("""\s+(?:feat\.?|ft\.?|part\.?|featuring|&)\s+|\s*[,;·]\s*""")
internal data class LyricIdentity(val song:String,val primary:String,val guests:Set<String>,val explicitGuests:Boolean)
internal fun lyricIdentity(title:String,artist:String):LyricIdentity{
    var song=lyricTitleKey(title)
    val guest=guestSuffix.find(song)
    if(guest!=null)song=song.removeRange(guest.range).trim()
    val artists=lyricsName(artist).split(artistCredit).map{it.trim()}.filter{it.isNotBlank()}
    val primary=lyricArtistKey(artists.firstOrNull().orEmpty())
    // Remove an exact uploader prefix, but never an arbitrary title fragment.
    val prefix=artists.firstOrNull().orEmpty()+" - "
    if(prefix.length>3&&song.startsWith(prefix))song=song.removePrefix(prefix).trim()
    song=song.replace(Regex("""(?:\s*[-–]\s*ao vivo|\s*\(ao vivo\)|\s*\(live\)|\s*\[live\])+$""")," (ao vivo)")
    val guests=(artists.drop(1)+guest?.groupValues?.get(1).orEmpty().split(artistCredit))
        .map(::lyricsName).filter{it.isNotBlank()&&it!=primary}.toSet()
    // Documented composition alias; does not remove musical version descriptors.
    if(primary=="gamadinho"&&song=="chuva de arroz (instinto)")song="instinto"
    return LyricIdentity(song,primary,guests,guest!=null||Regex("""\s+(?:feat\.?|ft\.?|part\.?|featuring)\s+""").containsMatchIn(lyricsName(artist)))
}
internal fun lyricSameSong(title:String,artist:String,row:LyricsMatch,strict:Boolean):Boolean{
    val a=lyricIdentity(title,artist);val b=lyricIdentity(row.title,row.artist)
    if(a.song.isBlank()||a.primary.isBlank()||a.song!=b.song||a.primary!=b.primary)return false
    if(strict)return a.guests==b.guests
    // Missing guest metadata can still identify the composition; conflicting explicit credits cannot.
    return a.guests==b.guests||(a.guests.isEmpty()&&b.explicitGuests)||(b.guests.isEmpty()&&a.explicitGuests)
}
internal fun chooseLyrics(title:String,artist:String,seconds:Long,rows:List<LyricsMatch>):LyricsMatch?{
    if(seconds<=0||title.isBlank()||artist.isBlank())return null
    val matches=rows.filter{row->
        if(!lyricSameSong(title,artist,row,strict=row.synced)||
            !row.seconds.isFinite()||abs(row.seconds-seconds)>2.0||!validLyricText(row.text))return@filter false
        val lines=parseLyrics(row.text)
        lines.any{it.text.isNotBlank()}&&(if(row.synced) lines.any{it.at!=null}&&lines.all{it.at==null||it.at<=seconds*1000L+2000L} else lines.all{it.at==null})
    }
    return matches.sortedWith(compareByDescending<LyricsMatch>{it.synced}.thenBy{abs(it.seconds-seconds)}).firstOrNull()
}
// Unverified recording: show only untimed text for exact song identity; never borrow timestamps.
internal fun choosePlainLyrics(title:String,artist:String,seconds:Long,rows:List<LyricsMatch>):LyricsMatch?{
    if(title.isBlank()||artist.isBlank())return null
    val matching=rows.filter{!it.synced&&lyricSameSong(title,artist,it,strict=false)&&it.seconds.isFinite()&&it.seconds>0&&
        validLyricText(it.text)&&parseLyrics(it.text).let{lines->lines.isNotEmpty()&&lines.all{line->line.at==null}}}
    return matching.minByOrNull{abs(it.seconds-seconds)}
}
// LRCLIB is the only online provider. No external lyrics browser fallback.
internal object OnlineLyrics{
    val enabled:Boolean get()=BuildConfig.DEBUG||BuildConfig.NERO_ONLINE_LYRICS_PILOT
    private data class Key(val title:String,val artist:String,val seconds:Long)
    private data class Cached(val at:Long,val match:LyricsMatch?)
    private val mutex=Mutex()
    private val cache=LinkedHashMap<Key,Cached>(32,0.75f,true)
    private var retryAfterAt=0L
    suspend fun lookup(title:String,artist:String,seconds:Long,force:Boolean=false):LyricsMatch?{
        if(!enabled||seconds<=0||title.isBlank()||artist.isBlank())return null
        val identity=lyricIdentity(title,artist)
        val key=Key(identity.song,identity.primary+"|"+identity.guests.sorted().joinToString("|")+"|"+identity.explicitGuests,seconds)
        return mutex.withLock{
            val prior=cache[key]
            val age=prior?.let{SystemClock.elapsedRealtime()-it.at}
            if(prior!=null&&age!=null&&age in 0L..(if(force)15000L else if(prior.match==null)120000L else if(prior.match.synced)1800000L else 600000L))return@withLock prior.match
            if(SystemClock.elapsedRealtime()<retryAfterAt){
                if(prior?.match!=null)return@withLock prior.match
                throw LyricsRateLimitException()
            }
            val result=fetch(title,artist,seconds)
            cache[key]=Cached(SystemClock.elapsedRealtime(),result)
            while(cache.size>32)cache.remove(cache.keys.first())
            result
        }
    }
    private suspend fun fetch(title:String,artist:String,seconds:Long):LyricsMatch?=withContext(Dispatchers.IO){
        if(seconds<=0||title.isBlank()||artist.isBlank())return@withContext null
        val cleanArtist=artist.trim().replace(Regex(" - Topic$",RegexOption.IGNORE_CASE),"")
        val identity=lyricIdentity(title,artist)
        val queries=listOf(
            title.trim() to cleanArtist,
            identity.song to identity.primary,
            identity.song to if(identity.primary=="grupo revelacao")"Revelação" else cleanArtist
        ).distinctBy{lyricsName(it.first) to lyricsName(it.second)}
        val all=mutableListOf<LyricsMatch>()
        var failure:Exception?=null
        var succeeded=false
        try{
            if(seconds in 1L..3600L)all+=fetchRows(title.trim(),cleanArtist,seconds)
            succeeded=true
            val exact=chooseLyrics(title,artist,seconds,all)
            if(exact?.synced==true)return@withContext exact
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:LyricsAuthException){throw e}
        catch(e:LyricsRateLimitException){throw e}
        catch(e:Exception){failure=e}
        if(seconds in 1L..3600L&&(lyricsName(title)!=identity.song||lyricsName(cleanArtist)!=identity.primary)){
            kotlinx.coroutines.delay(300L)
            try{
                all+=fetchRows(identity.song,identity.primary,seconds)
                succeeded=true
                val exact=chooseLyrics(title,artist,seconds,all)
                if(exact?.synced==true)return@withContext exact
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:LyricsAuthException){throw e}
            catch(e:LyricsRateLimitException){
                return@withContext chooseLyrics(title,artist,seconds,all)?:choosePlainLyrics(title,artist,seconds,all)?:throw e
            }catch(e:Exception){failure=e}
        }
        for((index,pair) in (queries+listOf(identity.song to identity.primary)).withIndex()){
            val (queryTitle,queryArtist)=pair
            val broad=index==queries.size
            kotlinx.coroutines.delay(300L)
            try{
                all+=fetchRows(queryTitle,queryArtist,broad=broad)
                succeeded=true
                val match=chooseLyrics(title,artist,seconds,all)
                if(match?.synced==true)return@withContext match
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:LyricsAuthException){throw e}
            catch(e:LyricsRateLimitException){
                val known=chooseLyrics(title,artist,seconds,all)?:choosePlainLyrics(title,artist,seconds,all)
                if(known!=null)return@withContext known
                throw e
            }
            catch(e:Exception){failure=e}
        }
        if(!succeeded&&failure!=null)throw failure
        chooseLyrics(title,artist,seconds,all)?:choosePlainLyrics(title,artist,seconds,all)
    }
    private fun fetchRows(title:String,artist:String,seconds:Long?=null,broad:Boolean=false):List<LyricsMatch>{
        val builder=Uri.parse(if(seconds!=null)"https://lrclib.net/api/get" else "https://lrclib.net/api/search").buildUpon()
        if(broad)builder.appendQueryParameter("q",(title+" "+artist).take(250))
        else builder.appendQueryParameter("track_name",title.take(200)).appendQueryParameter("artist_name",artist.take(200))
        if(seconds!=null)builder.appendQueryParameter("duration",seconds.toString())
        val uri=builder.build()
        val connection=URL(uri.toString()).openConnection() as HttpURLConnection
        connection.connectTimeout=10000;connection.readTimeout=15000;connection.instanceFollowRedirects=false
        connection.setRequestProperty("Accept","application/json")
        connection.setRequestProperty("Lrclib-App-Id","lMzKnT1YDlhNdKR7fJb0zCZRm_xNoSp_Umjh0Nx7WyU")
        connection.setRequestProperty("User-Agent","NERO Music/1.4.1 (https://github.com/timachado/NERO-m-sic)")
        try{
            val status=connection.responseCode
            if(status==401||status==403)throw LyricsAuthException()
            if(status==429||status==503){
                retryAfterAt=SystemClock.elapsedRealtime()+lyricRetryDelayMs(connection.getHeaderField("Retry-After"),kotlin.random.Random.nextDouble(0.0,0.3))
                throw LyricsRateLimitException()
            }
            if(status==404)return emptyList()
            check(status==200)
            val bytes=connection.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=1024*1024);out.write(buffer,0,n)}
                out.toByteArray()
            }
            val payload=bytes.toString(Charsets.UTF_8)
            val rows=if(seconds!=null)JSONArray().put(JSONObject(payload)) else JSONArray(payload)
            return (0 until minOf(rows.length(),50)).flatMap{i->
                val row=rows.optJSONObject(i)?:return@flatMap emptyList<LyricsMatch>()
                if(row.optBoolean("instrumental"))return@flatMap emptyList<LyricsMatch>()
                val name=row.optString("trackName");val performer=row.optString("artistName");val length=row.optDouble("duration",Double.NaN)
                listOfNotNull(
                    row.optString("syncedLyrics").takeIf{it!="null"&&validLyricText(it)}?.let{LyricsMatch(name,performer,length,it,true)},
                    row.optString("plainLyrics").takeIf{it!="null"&&validLyricText(it)}?.let{LyricsMatch(name,performer,length,it,false)}
                        ?:row.optString("syncedLyrics").takeIf{it!="null"&&validLyricText(it)}?.let{timed->
                            val lines=parseLyrics(timed)
                            if(lines.any{it.at!=null}&&lines.any{it.text.isNotBlank()})
                                LyricsMatch(name,performer,length,lines.filter{it.text.isNotBlank()}.joinToString("\n"){it.text},false)
                            else null
                        }
                )
            }
        }finally{connection.disconnect()}
    }
}
