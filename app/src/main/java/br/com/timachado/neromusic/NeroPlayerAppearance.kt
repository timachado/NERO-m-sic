package br.com.timachado.neromusic

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class NeroPlayerTheme(val label:String,val primary:Long,val secondary:Long,val panel:Long,val background:Long,val description:String){
    AURORA("Aurora Neon",0xFF39FF14,0xFF00E5FF,0xFF17262D,0xFF000000,"Energia neon e identidade original NERO."),
    OCEAN("Ocean Pulse",0xFF38CFFF,0xFF9AB6FF,0xFF14263D,0xFF080F20,"Azul oceânico, frescor e tranquilidade."),
    VIOLET("Violet Wave",0xFFC9A5FF,0xFFFF91D4,0xFF2B193F,0xFF120B21,"Violeta envolvente e personalidade moderna."),
    GOLD("Midnight Gold",0xFFFFD170,0xFFFFA66B,0xFF31271A,0xFF16100A,"Dourado noturno, brilho e elegância."),
    CAFE("Midnight Café",0xFFE8BB87,0xFFE9A3B6,0xFF3B2028,0xFF170E0D,"Espresso, vinho e rosé: romance à meia-noite."),
    RUBY("Ruby Night",0xFFFF6983,0xFFFFB37A,0xFF351922,0xFF17080F,"Vermelho intenso e brilho de palco."),
    ICE("Glacier",0xFFB9F5FF,0xFF8AC1E6,0xFF172B35,0xFF090F16,"Gelo, azul e minimalismo."),
    OBSIDIAN("Obsidian Gold",0xFFD4AF37,0xFFFFE19C,0xFF171717,0xFF000000,"Preto absoluto e dourado sofisticado."),
    EMERALD("Emerald Beat",0xFF34D399,0xFF6EE7B7,0xFF09281D,0xFF03140D,"Esmeralda profunda e elegante."),
    CYBER("Cyber Neon",0xFFFCEE09,0xFFFF65BC,0xFF21152B,0xFF101014,"Amarelo elétrico e rosa neon."),
    TITANIUM("Silver Titanium",0xFFE4E4E7,0xFFA1A1AA,0xFF27272A,0xFF09090B,"Titânio, grafite e prata."),
    SUNSET("Sunset Flow",0xFFFFB347,0xFFFF739F,0xFF38202E,0xFF21101D,"Cores quentes do pôr do sol."),
    CRIMSON("Crimson Blood",0xFFFF6374,0xFFFFB3BC,0xFF350008,0xFF000000,"Preto e vermelho intenso."),
    SAPPHIRE("Royal Sapphire",0xFF91B1FF,0xFFD4AF37,0xFF14244A,0xFF03091C,"Safira e detalhes dourados."),
    PHANTOM("Phantom AMOLED",0xFFFFFFFF,0xFFB5B5B5,0xFF101010,0xFF000000,"Preto absoluto e branco."),
    ROSE("Rose Diamond",0xFFE8B4B8,0xFFFFE4EE,0xFF412535,0xFF1C1018,"Rosé metálico e delicado."),
    CHAMELEON("NERO Chameleon",0xFFB4E8DE,0xFFC4D8FF,0xFF17262D,0xFF000000,"Cores adaptadas à capa no player."),
    CUSTOM("NERO Custom",0xFFD4AF37,0xFF00E5FF,0xFF171717,0xFF000000,"Combine suas próprias cores.");
    val free:Boolean get()=this==AURORA||this==PHANTOM||this==SUNSET
}
internal val LocalNeroTheme=staticCompositionLocalOf{NeroPlayerTheme.AURORA}
internal fun NeroPlayerTheme.scheme()=palette().scheme()
internal fun NeroStudioPalette.scheme()=darkColorScheme(
    primary=Color(primary),secondary=Color(secondary),tertiary=Color(secondary),
    background=Color(background),surface=Color(surface),
    surfaceVariant=Color(panel),primaryContainer=Color(panel),secondaryContainer=Color(panel),tertiaryContainer=Color(panel),
    onPrimary=Color.Black,onSecondary=Color.Black,onTertiary=Color.Black,
    onPrimaryContainer=Color(primary),onSecondaryContainer=Color(secondary),onTertiaryContainer=Color(secondary),
    onBackground=Color.White,onSurface=Color.White,onSurfaceVariant=Color(0xFFD1D5DB),
    outline=Color(secondary).copy(alpha=.65f),outlineVariant=Color(secondary).copy(alpha=.24f),
    surfaceContainerLowest=Color(background),surfaceContainerLow=Color(panel),surfaceContainer=Color(panel),
    surfaceContainerHigh=Color(panel),surfaceContainerHighest=Color(panel),surfaceTint=Color(primary)
)
internal fun effectivePlayerTheme(stored:String?,verified:Boolean):NeroPlayerTheme {
    val theme=NeroPlayerTheme.entries.firstOrNull{it.name==stored}?:NeroPlayerTheme.AURORA
    return if(verified||theme.free)theme else NeroPlayerTheme.AURORA
}
internal object PlayerAppearanceStore{
    fun prefs(context:Context)=context.getSharedPreferences("nero_player_appearance",Context.MODE_PRIVATE)
    internal fun key(uid:String)=NeroAccountLibraryStore.fileName(uid)
    fun read(context:Context,uid:String)=prefs(context).getString(key(uid),null)
    fun write(context:Context,uid:String,theme:NeroPlayerTheme){
        require(NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==uid)
        prefs(context).edit().putString(key(uid),theme.name).apply()
    }
}
internal suspend fun verifiedPremium(context:Context,uid:String):Boolean{
    if(!NeroSupabase.identityReady.value||NeroSupabase.activeUid.value!=uid)return false
    return try{
        readNeroSubscription(context,uid)?.phase?.premium==true
    }catch(e:CancellationException){throw e}catch(_:Exception){false}
}

@Composable
internal fun rememberNeroPlayerTheme():NeroPlayerTheme{
    val context=LocalContext.current
    val uid by NeroSupabase.activeUid.collectAsState()
    val ready by NeroSupabase.identityReady.collectAsState()
    val prefs=remember(context){PlayerAppearanceStore.prefs(context)}
    var revision by remember{mutableIntStateOf(0)}
    DisposableEffect(prefs){
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,_->revision++}
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    val stored=remember(uid,ready,revision){if(ready&&uid!=null)PlayerAppearanceStore.read(context,requireNotNull(uid))else null}
    var verified by remember(uid,ready,stored){mutableStateOf(false)}
    LaunchedEffect(uid,ready,stored){
        val owner=uid
        if(!ready||owner==null||effectivePlayerTheme(stored,true).free)return@LaunchedEffect
        while(true){
            verified=verifiedPremium(context,owner)
            delay(300000L)
        }
    }
    return effectivePlayerTheme(stored,verified)
}

@Composable
internal fun NeroPlayerAppearance(uid:String,enabled:Boolean){
    NeroStudioSelector(uid,enabled)
}

@Composable
internal fun NeroStudioEntry(uid:String,enabled:Boolean=true){
    var open by remember(uid){mutableStateOf(false)}
    Button(enabled=enabled,onClick={open=true},modifier=Modifier.fillMaxWidth()){Text("NERO Studio · Trocar tema do player")}
    if(open)NeroStudioDialog(uid,onClose={open=false})
}

@Composable
internal fun NeroStudioDialog(uid:String,onClose:()->Unit){
    AlertDialog(onDismissRequest=onClose,title={Text("Temas do player")},text={
        Column(Modifier.heightIn(max=520.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            NeroPlayerAppearance(uid,true)
        }
    },confirmButton={TextButton(onClick=onClose){Text("Concluir")}})
}
