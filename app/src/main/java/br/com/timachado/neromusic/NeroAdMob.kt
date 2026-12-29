package br.com.timachado.neromusic

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

internal fun neroExternalAdAllowed(enabled:Boolean, free:Boolean, consent:Boolean, initialized:Boolean):Boolean =
    enabled && free && consent && initialized

private fun Context.neroActivity():Activity? = when(this){
    is Activity -> this
    is ContextWrapper -> baseContext.takeUnless{it===this}?.neroActivity()
    else -> null
}

// The pilot never calls playback/session controls. Advertising failure is non-fatal.
@Composable
internal fun rememberNeroExternalAds(free:Boolean, canPrompt:Boolean):Boolean {
    if(!BuildConfig.NERO_ADMOB_ENABLED)return false
    val activity=LocalContext.current.neroActivity()?:return false
    // A QA APK uses real unit IDs only on devices the SDK recognizes as test devices.
    val qaEligible=remember(activity){
        if(!BuildConfig.NERO_ADMOB_LIVE_QA)true
        else try{
            val ids=BuildConfig.NERO_ADMOB_QA_DEVICES.split(',').filter{it.isNotBlank()}
            if(ids.isEmpty())false else {
                MobileAds.setRequestConfiguration(RequestConfiguration.Builder().setTestDeviceIds(ids).build())
                AdRequest.Builder().build().isTestDevice(activity)
            }
        }catch(_:Exception){false}
    }
    if(!qaEligible)return false
    val info=remember(activity){UserMessagingPlatform.getConsentInformation(activity)}
    val eligible by rememberUpdatedState(free&&canPrompt)
    var inFlight by remember(activity){mutableStateOf(false)}
    var updated by remember(activity){mutableStateOf(false)}
    var consent by remember(activity){mutableStateOf(false)}
    var initialized by remember(activity){mutableStateOf(false)}
    var started by remember(activity){mutableStateOf(false)}
    LaunchedEffect(free,canPrompt,updated,inFlight){
        if(!free||!canPrompt||updated||inFlight)return@LaunchedEffect
        inFlight=true
        info.requestConsentInfoUpdate(activity,ConsentRequestParameters.Builder().build(),{
            if(!eligible||activity.isFinishing||activity.isDestroyed){
                inFlight=false
            }else{
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity){
                    consent=info.canRequestAds()
                    updated=true
                    inFlight=false
                }
            }
        },{
            // Never use a failed consent refresh to enable new advertising.
            consent=false
            updated=true
            inFlight=false
        })
    }
    LaunchedEffect(free,consent){
        if(free&&consent&&!started){
            started=true
            try{
                MobileAds.setAppMuted(true)
                MobileAds.initialize(activity.applicationContext){initialized=true}
            }catch(_:Exception){initialized=false}
        }
    }
    return neroExternalAdAllowed(BuildConfig.NERO_ADMOB_ENABLED,free,consent&&info.canRequestAds(),initialized)
}

@Composable
internal fun NeroAdMobBanner(){
    val context=LocalContext.current
    BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
        if(maxWidth>=320.dp){
            val ad=remember(context){AdView(context).apply{
                setAdSize(AdSize.BANNER)
                adUnitId=BuildConfig.NERO_ADMOB_BANNER
            }}
            var loaded by remember(ad){mutableStateOf(false)}
            DisposableEffect(ad){
                ad.adListener=object:AdListener(){
                    override fun onAdLoaded(){loaded=true}
                    override fun onAdFailedToLoad(error:LoadAdError){loaded=false}
                }
                ad.loadAd(AdRequest.Builder().build())
                onDispose{ad.adListener=object:AdListener(){};ad.destroy()}
            }
            Column(horizontalAlignment=Alignment.CenterHorizontally){
                if(loaded)Text(if(BuildConfig.NERO_ADMOB_TEST||BuildConfig.NERO_ADMOB_LIVE_QA)"Publicidade de teste" else "Publicidade",style=MaterialTheme.typography.labelSmall)
                AndroidView(factory={ad},modifier=Modifier.width(320.dp).height(if(loaded)50.dp else 1.dp))
                if(loaded)Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
internal fun NeroAdMobPrivacyOptions(){
    if(!BuildConfig.NERO_ADMOB_ENABLED)return
    val activity=LocalContext.current.neroActivity()?:return
    val info=remember(activity){UserMessagingPlatform.getConsentInformation(activity)}
    if(info.privacyOptionsRequirementStatus==ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED){
        TextButton(onClick={UserMessagingPlatform.showPrivacyOptionsForm(activity){}},
            modifier=Modifier.fillMaxWidth()){Text("Preferências de publicidade")}
    }
}

internal fun neroInterstitialAllowed(eligible:Boolean, playbackIdle:Boolean, surfaceIdle:Boolean, destination:Int):Boolean =
    eligible && playbackIdle && surfaceIdle && destination in setOf(0,3)

// Preload only while eligible. A request that finishes after leaving the eligible
// surface is discarded. Never show in reaction to a playback event.
@Composable
internal fun rememberNeroInterstitial(eligible:Boolean): ()->Boolean {
    val activity=LocalContext.current.neroActivity()
    val currentEligibility by rememberUpdatedState(eligible)
    var ad by remember(activity){mutableStateOf<InterstitialAd?>(null)}
    var loadedAt by remember(activity){mutableLongStateOf(0L)}
    var showing by remember(activity){mutableStateOf(false)}
    var generation by remember(activity){mutableIntStateOf(0)}
    LaunchedEffect(eligible,showing,generation,activity){
        if(!eligible||showing||activity==null){
            ad=null
            return@LaunchedEffect
        }
        var active=true
        try{
            InterstitialAd.load(activity,BuildConfig.NERO_ADMOB_INTERSTITIAL,AdRequest.Builder().build(),
                object:InterstitialAdLoadCallback(){
                    override fun onAdLoaded(result:InterstitialAd){
                        if(active&&currentEligibility&&!showing&&!activity.isDestroyed){
                            ad=result
                            loadedAt=android.os.SystemClock.elapsedRealtime()
                        }
                    }
                    override fun onAdFailedToLoad(error:LoadAdError){if(active)ad=null}
                })
            try{ kotlinx.coroutines.delay(55*60_000L) }finally{active=false;ad=null}
            generation++
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){ad=null}
    }
    return tryShow@{
        val ready=ad
        if(!currentEligibility||showing||activity==null||activity.isFinishing||activity.isDestroyed||
            !activity.hasWindowFocus()||ready==null||
            android.os.SystemClock.elapsedRealtime()-loadedAt>=55*60_000L)return@tryShow false
        ad=null
        showing=true
        ready.fullScreenContentCallback=object:FullScreenContentCallback(){
            override fun onAdDismissedFullScreenContent(){showing=false;generation++}
            override fun onAdFailedToShowFullScreenContent(error:AdError){showing=false;generation++}
        }
        try{ready.show(activity);true}catch(_:Exception){showing=false;generation++;false}
    }
}
