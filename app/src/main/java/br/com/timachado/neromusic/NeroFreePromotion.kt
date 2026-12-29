package br.com.timachado.neromusic

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

// Ads are informational only. This policy does not grant or revoke playback access.
// A paid or unknown account never sees an ad while its subscription is being checked.
internal fun neroCanShowFreePromotion(identityReady:Boolean,owner:String?,phase:NeroSubscriptionPhase?,premiumSignal:Boolean):Boolean =
    identityReady&&!premiumSignal&&(owner==null||phase in setOf(
        NeroSubscriptionPhase.FREE,NeroSubscriptionPhase.EXPIRED,NeroSubscriptionPhase.REVOKED))

internal class NeroFreeAdCadence {
    private var navigations=0
    private var shown=0
    private var lastShown:Long?=null
    fun navigation(eligible:Boolean,changedTab:Boolean,now:Long):Boolean{
        if(!eligible||!changedTab||now<0L||shown>=2)return false
        navigations=(navigations+1).coerceAtMost(5)
        if(navigations<5||lastShown?.let{now-it<480_000L}==true)return false
        navigations=0
        shown++
        lastShown=now
        return true
    }
}
@Composable
internal fun rememberNeroFreeAds(uid:String?,identityReady:Boolean,safeSurface:Boolean):Boolean {
    val context=LocalContext.current.applicationContext
    val premiumSignal by NeroPlaybackAccess.premium.collectAsState()
    var phase by remember(uid,identityReady,safeSurface,premiumSignal){mutableStateOf<NeroSubscriptionPhase?>(null)}
    LaunchedEffect(uid,identityReady,safeSurface,premiumSignal){
        if(!identityReady||!safeSurface||premiumSignal||uid==null)return@LaunchedEffect
        while(true){
            val result=try{readNeroSubscription(context,uid)}
                catch(e:CancellationException){throw e}catch(_:Exception){null}
            if(!NeroSupabase.identityReady.value||NeroSupabase.activeUid.value!=uid)break
            phase=result?.phase
            delay(60_000L)
        }
    }
    return safeSurface&&neroCanShowFreePromotion(identityReady,uid,phase,premiumSignal)
}
@Composable
internal fun NeroFreePromotionBanner(onPremium:()->Unit){
    Surface(color=MaterialTheme.colorScheme.surfaceVariant,modifier=Modifier.fillMaxWidth()){
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Column(Modifier.weight(1f)){
                Text("Publicidade · NERO Music",fontSize=10.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Ouça sem anúncios com Premium",fontSize=13.sp,fontWeight=FontWeight.SemiBold)
            }
            TextButton(onClick=onPremium){Text("Ver Premium",fontSize=12.sp)}
        }
    }
}
@Composable
internal fun NeroFreePromotionDialog(onContinue:()->Unit,onPremium:()->Unit){
    AlertDialog(onDismissRequest=onContinue,
        title={Text("Mais liberdade com Premium")},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Publicidade · NERO Music",style=MaterialTheme.typography.labelSmall)
            Text("Sem anúncios promocionais, controle completo da fila, reprodução na ordem escolhida e recursos exclusivos.")
            Text("Você pode continuar usando o NERO Free.",style=MaterialTheme.typography.bodySmall)
        }},
        confirmButton={Button(onClick=onPremium){Text("Conhecer Premium")}},
        dismissButton={TextButton(onClick=onContinue){Text("Continuar grátis")}})
}
