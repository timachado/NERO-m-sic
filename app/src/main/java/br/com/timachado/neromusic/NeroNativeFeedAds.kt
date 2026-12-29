package br.com.timachado.neromusic

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.VideoOptions
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.nativead.NativeAdView

internal val LocalNeroNativeFeedAds = compositionLocalOf { false }

internal fun neroNativeFeedAllowed(externalEligible:Boolean, destination:Int, unitId:String):Boolean =
    externalEligible && destination in setOf(1,3) && unitId.isNotBlank()

internal data class NeroFeedAdLoad(val ad:NativeAd?=null,val pending:Boolean=false)

// Keep the request outside the LazyColumn item to avoid requesting more ads as it scrolls.
@Composable
internal fun rememberNeroFeedAd(eligible:Boolean):NeroFeedAdLoad {
    val context=LocalContext.current
    val enabled=eligible&&BuildConfig.NERO_ADMOB_NATIVE.isNotBlank()
    var state by remember(context,enabled){mutableStateOf(NeroFeedAdLoad(pending=enabled))}
    val currentEligibility by rememberUpdatedState(enabled)
    LaunchedEffect(enabled,state.pending){
        if(enabled&&state.pending){kotlinx.coroutines.delay(10_000L);state=NeroFeedAdLoad()}
    }
    DisposableEffect(context,enabled){
        var active=true
        var owned:NativeAd?=null
        if(enabled){
            try{
                AdLoader.Builder(context,BuildConfig.NERO_ADMOB_NATIVE)
                    .forNativeAd{ result ->
                        if(!active||!currentEligibility||!state.pending){result.destroy()}
                        else {
                            owned?.destroy()
                            owned=result
                            state=NeroFeedAdLoad(ad=result)
                        }
                    }
                    .withAdListener(object:AdListener(){
                        override fun onAdFailedToLoad(error:LoadAdError){if(active)state=NeroFeedAdLoad()}
                    })
                    .withNativeAdOptions(NativeAdOptions.Builder()
                        .setVideoOptions(VideoOptions.Builder().setStartMuted(true).build())
                        .build())
                    .build()
                    .loadAd(AdRequest.Builder().build())
            }catch(_:Exception){state=NeroFeedAdLoad()}
        }
        onDispose {
            active=false
            owned?.destroy()
        }
    }
    // No stale creatives when membership or consent eligibility changes.
    return if(enabled)state else NeroFeedAdLoad()
}

private fun Context.dp(value:Int):Int=(value*resources.displayMetrics.density+0.5f).toInt()

@Composable
internal fun NeroNativeFeedCard(ad:NativeAd){
    key(ad){
        AndroidView(factory={context->neroNativeView(context,ad)},
            modifier=Modifier.fillMaxWidth(),onRelease={it.destroy()})
    }
}

private fun neroNativeView(context:Context,ad:NativeAd):NativeAdView {
    val d=context::dp
    val card=NativeAdView(context)
    card.background=GradientDrawable().apply{
        setColor(Color.rgb(24,36,40))
        cornerRadius=d(14).toFloat()
        setStroke(d(1),Color.rgb(44,73,77))
    }
    val column=LinearLayout(context).apply{
        orientation=LinearLayout.VERTICAL
        setPadding(d(12),d(10),d(12),d(12))
    }
    card.addView(column,LinearLayout.LayoutParams(-1,-2))
    // Reserve top-right space for the SDK-managed AdChoices overlay.
    fun label(value:String,size:Float,color:Int):TextView=TextView(context).apply{
        text=value;textSize=size;setTextColor(color)
    }
    val attribution=label(if(BuildConfig.NERO_ADMOB_TEST||BuildConfig.NERO_ADMOB_LIVE_QA)"Publicidade de teste" else "Publicidade",12f,Color.rgb(193,231,234)).apply{
        setPadding(0,0,d(42),d(10))
        setTypeface(typeface,Typeface.BOLD)
        minHeight=d(28)
    }
    column.addView(attribution,LinearLayout.LayoutParams(-1,-2))
    val header=LinearLayout(context).apply{orientation=LinearLayout.HORIZONTAL;gravity=android.view.Gravity.CENTER_VERTICAL}
    column.addView(header,LinearLayout.LayoutParams(-1,-2))
    val icon=ImageView(context).apply{
        scaleType=ImageView.ScaleType.FIT_CENTER
        val drawable=ad.icon?.drawable
        if(drawable!=null)setImageDrawable(drawable)else visibility=View.GONE
    }
    header.addView(icon,LinearLayout.LayoutParams(d(42),d(42)).apply{marginEnd=d(10)})
    card.iconView=icon
    val headline=label(ad.headline.orEmpty(),17f,Color.WHITE).apply{
        setTypeface(typeface,Typeface.BOLD)
        maxLines=2
        ellipsize=android.text.TextUtils.TruncateAt.END
    }
    header.addView(headline,LinearLayout.LayoutParams(0,-2,1f))
    card.headlineView=headline
    val media=MediaView(context)
    val mediaContent=ad.mediaContent
    media.visibility=if(mediaContent==null)View.GONE else View.VISIBLE
    column.addView(media,LinearLayout.LayoutParams(-1,d(160)).apply{topMargin=d(8)})
    card.mediaView=media
    if(mediaContent!=null)media.mediaContent=mediaContent
    val body=label(ad.body.orEmpty(),14f,Color.rgb(220,229,231)).apply{
        visibility=if(ad.body.isNullOrBlank())View.GONE else View.VISIBLE
        maxLines=3
        ellipsize=android.text.TextUtils.TruncateAt.END
        setPadding(0,d(6),0,0)
    }
    column.addView(body,LinearLayout.LayoutParams(-1,-2))
    card.bodyView=body
    val cta=Button(context).apply{
        text=ad.callToAction.orEmpty()
        visibility=if(ad.callToAction.isNullOrBlank())View.GONE else View.VISIBLE
        isAllCaps=false
        minHeight=d(48)
        backgroundTintList=ColorStateList.valueOf(Color.rgb(48,240,20))
        setTextColor(Color.BLACK)
    }
    column.addView(cta,LinearLayout.LayoutParams(-1,-2).apply{topMargin=d(6)})
    card.callToActionView=cta
    // All ad interaction is handled by the SDK, not custom click listeners.
    card.setNativeAd(ad)
    return card
}
