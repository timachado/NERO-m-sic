package br.com.timachado.neromusic

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.OffsetDateTime

internal val LocalNeroDirectFeedAds = compositionLocalOf { false }

internal fun neroDirectFeedAllowed(freeEligible:Boolean,destination:Int):Boolean =
    freeEligible && destination in setOf(1,3)

internal fun neroDirectFallbackAllowed(freeEligible:Boolean,externalPending:Boolean,externalLoaded:Boolean):Boolean =
    freeEligible && !externalPending && !externalLoaded

internal fun neroSponsorUrl(raw:String):String? {
    if(raw.length !in 1..500 || raw.any{it.isWhitespace()})return null
    return try {
        val uri=URI(raw)
        val host=uri.host?.lowercase() ?: return null
        if(uri.scheme!="https" || uri.userInfo!=null || uri.port !in listOf(-1,443) ||
            !host.matches(Regex("[a-z0-9][a-z0-9.-]*[.][a-z]{2,}")) ||
            host.endsWith(".localhost") || host.endsWith(".local") || host.contains(".."))null else uri.toASCIIString()
    }catch(_:Exception){null}
}

internal data class NeroDirectCampaign(val advertiser:String,val headline:String,val body:String,val cta:String,val url:String,val endsAt:Long)

private object NeroCampaigns {
    private val mutex=Mutex()
    private var cached:NeroDirectCampaign?=null
    private var fetchedAt:Long?=null
    suspend fun read():NeroDirectCampaign?=mutex.withLock{
        val now=SystemClock.elapsedRealtime()
        val stillActive=cached?.takeIf{it.endsAt>System.currentTimeMillis()}
        if(fetchedAt?.let{now-it in 0L..59_999L}==true)return@withLock stillActive
        // A missing table or unavailable network must never affect playback.
        val result=try{withContext(Dispatchers.IO){fetch()}}
            catch(e:CancellationException){throw e}catch(_:Exception){null}
        cached=result
        fetchedAt=SystemClock.elapsedRealtime()
        result
    }
    private fun fetch():NeroDirectCampaign? {
        if(BuildConfig.SUPABASE_URL.isBlank()||BuildConfig.SUPABASE_KEY.isBlank())return null
        val path="/rest/v1/nero_ad_campaigns_v1?select=advertiser,headline,body,cta,destination_url,ends_at&order=priority.desc,starts_at.desc,id.asc&limit=3"
        val conn=URL(BuildConfig.SUPABASE_URL+path).openConnection() as HttpURLConnection
        conn.requestMethod="GET";conn.connectTimeout=4500;conn.readTimeout=5000;conn.instanceFollowRedirects=false
        // Read-only public campaign content; no bearer, account ID, query, listening history or tracking.
        conn.setRequestProperty("apikey",BuildConfig.SUPABASE_KEY)
        conn.setRequestProperty("Accept","application/json")
        try{
            if(conn.responseCode!=200)return null
            val raw=conn.inputStream.use{input->
                val out=ByteArrayOutputStream();val buf=ByteArray(2048)
                while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=24*1024);out.write(buf,0,n)}
                out.toString("UTF-8")
            }
            val rows=JSONArray(raw)
            for(i in 0 until minOf(rows.length(),3)){
                val row=rows.optJSONObject(i)?:continue
                val advertiser=row.optString("advertiser").trim()
                val headline=row.optString("headline").trim()
                val body=row.optString("body").trim()
                val cta=row.optString("cta").trim()
                val url=neroSponsorUrl(row.optString("destination_url"))?:continue
                val end=try{OffsetDateTime.parse(row.getString("ends_at")).toInstant().toEpochMilli()}catch(_:Exception){continue}
                if(advertiser.length !in 1..80 || headline.length !in 1..110 || body.length !in 1..240 || cta.length !in 1..32 || end<=System.currentTimeMillis())continue
                return NeroDirectCampaign(advertiser,headline,body,cta,url,end)
            }
            return null
        }finally{conn.disconnect()}
    }
}

@Composable
internal fun rememberNeroDirectCampaign(eligible:Boolean):NeroDirectCampaign? {
    var campaign by remember(eligible){mutableStateOf<NeroDirectCampaign?>(null)}
    LaunchedEffect(eligible){
        if(!eligible)return@LaunchedEffect
        while(true){
            campaign=campaign?.takeIf{it.endsAt>System.currentTimeMillis()}
            campaign=NeroCampaigns.read()
            val remaining=campaign?.let{(it.endsAt-System.currentTimeMillis()).coerceAtLeast(1000L)}?:60_000L
            delay(minOf(60_000L,remaining))
        }
    }
    return if(eligible)campaign?.takeIf{it.endsAt>System.currentTimeMillis()} else null
}

@Composable
internal fun NeroDirectCampaignCard(campaign:NeroDirectCampaign){
    val context=LocalContext.current
    OutlinedCard(modifier=Modifier.fillMaxWidth()){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            Text("Publicidade · "+campaign.advertiser,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(campaign.headline,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            Text(campaign.body,style=MaterialTheme.typography.bodyMedium)
            TextButton(onClick={
                // External page opens only on an explicit CTA and never for a Premium user.
                if(!NeroPlaybackAccess.premium.value && campaign.endsAt>System.currentTimeMillis()){
                    val url=neroSponsorUrl(campaign.url)
                    if(url!=null)try{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
                    catch(_:Exception){Toast.makeText(context,"Não foi possível abrir a publicidade.",Toast.LENGTH_SHORT).show()}
                }
            }){Text(campaign.cta)}
        }
    }
}
