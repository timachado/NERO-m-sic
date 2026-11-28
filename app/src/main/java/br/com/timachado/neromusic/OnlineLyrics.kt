package br.com.timachado.neromusic

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.os.SystemClock
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.text.Normalizer
import kotlin.math.abs

internal class LyricsAuthException:Exception()
internal data class LyricsMatch(val title:String,val artist:String,val seconds:Double,val text:String,val synced:Boolean)
internal fun lyricsName(value:String):String=Normalizer.normalize(value.trim(),Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"),"").replace(Regex(" - Topic$",RegexOption.IGNORE_CASE),"")
    .replace(Regex("\\s+")," ").trim().lowercase(Locale.ROOT)
internal fun lyricArtistKey(value:String):String=when(val key=lyricsName(value)){
    "grupo revelacao","revelacao"->"grupo revelacao"
    else->key
}
internal fun chooseLyrics(title:String,artist:String,seconds:Long,rows:List<LyricsMatch>):LyricsMatch?{
    if(seconds<=0||title.isBlank()||artist.isBlank())return null
    val matches=rows.filter{row->
        if(lyricsName(row.title)!=lyricsName(title)||lyricArtistKey(row.artist)!=lyricArtistKey(artist)||
            !row.seconds.isFinite()||abs(row.seconds-seconds)>2.0||!validLyricText(row.text))return@filter false
        val lines=parseLyrics(row.text)
        lines.any{it.text.isNotBlank()}&&(!row.synced||lines.any{it.at!=null}&&lines.all{it.at==null||it.at<=seconds*1000L+2000L})
    }
    return matches.sortedWith(compareByDescending<LyricsMatch>{it.synced}.thenBy{abs(it.seconds-seconds)}).firstOrNull()
}
// Intended provider order: licensed LyricFind first, LRCLIB as fallback.
// Only LRCLIB is wired in this pilot; no unofficial LyricFind endpoint is assumed.
internal const val PREFERRED_LYRICS_SOURCE="https://lyrics.lyricfind.com/"
internal object OnlineLyrics{
    val enabled:Boolean get()=BuildConfig.DEBUG||BuildConfig.NERO_ONLINE_LYRICS_PILOT
    private data class Key(val title:String,val artist:String,val seconds:Long)
    private data class Cached(val at:Long,val match:LyricsMatch?)
    private val mutex=Mutex()
    private val cache=LinkedHashMap<Key,Cached>()
    suspend fun lookup(title:String,artist:String,seconds:Long,force:Boolean=false):LyricsMatch?{
        if(!enabled||seconds<=0||title.isBlank()||artist.isBlank())return null
        val key=Key(lyricsName(title),lyricsName(artist),seconds)
        return mutex.withLock{
            val prior=cache[key]
            val age=prior?.let{SystemClock.elapsedRealtime()-it.at}
            if(prior!=null&&age!=null&&age in 0L..(if(force)15000L else if(prior.match==null)120000L else 600000L))return@withLock prior.match
            val result=fetch(title,artist,seconds)
            cache[key]=Cached(SystemClock.elapsedRealtime(),result)
            while(cache.size>12)cache.remove(cache.keys.first())
            result
        }
    }
    private suspend fun fetch(title:String,artist:String,seconds:Long):LyricsMatch?=withContext(Dispatchers.IO){
        if(seconds<=0||title.isBlank()||artist.isBlank())return@withContext null
        val uri=Uri.parse("https://lrclib.net/api/search").buildUpon()
            .appendQueryParameter("track_name",title.trim().take(200))
            .appendQueryParameter("artist_name",artist.trim().removeSuffix(" - Topic").take(200)).build()
        val connection=URL(uri.toString()).openConnection() as HttpURLConnection
        connection.connectTimeout=10000;connection.readTimeout=15000;connection.instanceFollowRedirects=false
        connection.setRequestProperty("Accept","application/json")
        connection.setRequestProperty("User-Agent","NERO Music/1.3.5 (https://github.com/timachado/NERO-m-sic)")
        try{
            val status=connection.responseCode
            if(status==401||status==403)throw LyricsAuthException()
            if(status==404)return@withContext null
            check(status==200)
            val bytes=connection.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=1024*1024);out.write(buffer,0,n)}
                out.toByteArray()
            }
            val rows=JSONArray(bytes.toString(Charsets.UTF_8))
            val candidates=(0 until minOf(rows.length(),50)).mapNotNull{i->
                val row=rows.optJSONObject(i)?:return@mapNotNull null
                if(row.optBoolean("instrumental"))return@mapNotNull null
                val synced=row.optString("syncedLyrics").takeUnless{it.isBlank()||it=="null"}
                val plain=row.optString("plainLyrics").takeUnless{it.isBlank()||it=="null"}
                val lyric=synced?:plain?:return@mapNotNull null
                if(lyric.length>256*1024)return@mapNotNull null
                LyricsMatch(row.optString("trackName"),row.optString("artistName"),row.optDouble("duration",Double.NaN),lyric,synced!=null)
            }
            chooseLyrics(title,artist,seconds,candidates)
        }finally{connection.disconnect()}
    }
}
