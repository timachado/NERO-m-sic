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
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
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
    return neroExternalAdAllowed(BuildConfig.NERO_ADMOB_ENABLED,free&&canPrompt,consent&&info.canRequestAds(),initialized)
}

@Composable
internal fun NeroAdMobBanner(){
    val context=LocalContext.current
    BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
        if(maxWidth>=336.dp){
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
                if(loaded)Text(if(BuildConfig.NERO_ADMOB_TEST)"Publicidade de teste" else "Publicidade",style=MaterialTheme.typography.labelSmall)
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
