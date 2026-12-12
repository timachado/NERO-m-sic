package br.com.timachado.neromusic

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class NeroStudioPalette(val primary:Long,val secondary:Long,val panel:Long,val background:Long,val surface:Long=panel)
internal fun NeroPlayerTheme.palette()=NeroStudioPalette(primary,secondary,panel,background,if(this==NeroPlayerTheme.AURORA)0xFF10171C else panel)
internal val neroCustomColors=listOf(0xFFD4AF37,0xFFFFE19C,0xFFFFFFFF,0xFFB5B5B5,0xFF39FF14,0xFF00E5FF,0xFF34D399,0xFF91B1FF,0xFFC9A5FF,0xFFFF91D4,0xFFFF6374,0xFFFFB347,0xFFFCEE09)
internal fun neroStudioColor(value:Long,default:Long):Long=value.takeIf{it in neroCustomColors}?:default
internal data class NeroStudioSettings(
    val theme:NeroPlayerTheme=NeroPlayerTheme.AURORA,val global:Boolean=true,val eco:Boolean=false,
    val atmosphere:Boolean=true,val bars:Boolean=true,val customPrimary:Long=0xFFD4AF37,val customSecondary:Long=0xFF00E5FF,
    val favorites:Set<String> = emptySet()
){
    // Dynamic cover colors are limited to the full player, never the entire app.
    val globalTheme get()=if(global&&theme!=NeroPlayerTheme.CHAMELEON)theme else NeroPlayerTheme.AURORA
    val showAtmosphere get()=atmosphere&&!eco
    val showBars get()=bars&&!eco
    fun palette(choice:NeroPlayerTheme=theme,tone:Color?=null):NeroStudioPalette=when(choice){
        NeroPlayerTheme.CUSTOM->choice.palette().copy(primary=neroStudioColor(customPrimary,choice.primary),secondary=neroStudioColor(customSecondary,choice.secondary))
        NeroPlayerTheme.CHAMELEON->if(tone==null)choice.palette()else{
            // Cover tones are deliberately dark. Mix with white for readable text/buttons.
            val bright=lerp(tone,Color.White,.68f).toArgb().toLong() and 0xffffffffL
            val companion=lerp(tone,Color(0xFFD1EAFF),.66f).toArgb().toLong() and 0xffffffffL
            choice.palette().copy(primary=bright,secondary=companion,panel=lerp(tone,Color.Black,.30f).toArgb().toLong() and 0xffffffffL)
        }
        else->choice.palette()
    }
}
internal val LocalNeroStudioSettings=staticCompositionLocalOf{NeroStudioSettings()}
private object NeroStudioStore{
    fun active(uid:String)=NeroSupabase.identityReady.value&&NeroSupabase.activeUid.value==uid
    fun read(c:Context,uid:String,theme:NeroPlayerTheme):NeroStudioSettings{
        if(!active(uid))return NeroStudioSettings()
        val p=PlayerAppearanceStore.prefs(c);val k=PlayerAppearanceStore.key(uid)+":"
        return NeroStudioSettings(theme,p.getBoolean(k+"global",true),p.getBoolean(k+"eco",false),
            p.getBoolean(k+"atmosphere",true),p.getBoolean(k+"bars",true),
            neroStudioColor(p.getLong(k+"primary",0xFFD4AF37),0xFFD4AF37),neroStudioColor(p.getLong(k+"secondary",0xFF00E5FF),0xFF00E5FF),
            p.getStringSet(k+"favorites",emptySet()).orEmpty().filter{n->NeroPlayerTheme.entries.any{it.name==n}}.toSet())
    }
    fun write(c:Context,uid:String,s:NeroStudioSettings,applyTheme:Boolean=false){
        require(active(uid))
        val k=PlayerAppearanceStore.key(uid)+":"
        val edit=PlayerAppearanceStore.prefs(c).edit().putBoolean(k+"global",s.global).putBoolean(k+"eco",s.eco)
            .putBoolean(k+"atmosphere",s.atmosphere).putBoolean(k+"bars",s.bars)
            .putLong(k+"primary",neroStudioColor(s.customPrimary,0xFFD4AF37)).putLong(k+"secondary",neroStudioColor(s.customSecondary,0xFF00E5FF))
            .putStringSet(k+"favorites",s.favorites.toSet())
        if(applyTheme)edit.putString(PlayerAppearanceStore.key(uid),s.theme.name)
        edit.apply()
    }
}
@Composable internal fun rememberNeroStudioSettings(theme:NeroPlayerTheme):NeroStudioSettings{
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
    return remember(uid,ready,theme,revision){if(ready&&uid!=null)NeroStudioStore.read(context,requireNotNull(uid),theme)else NeroStudioSettings()}
}
internal enum class NeroStudioCategory(val label:String){
    ALL("Todos"),FAVORITES("Favoritos"),CLASSIC("Clássicos"),LUXURY("Luxo"),NEON("Neon"),MINIMAL("Minimalistas"),DYNAMIC("Dinâmicos")
}
internal fun neroStudioCategory(theme:NeroPlayerTheme)=when(theme){
    NeroPlayerTheme.AURORA,NeroPlayerTheme.OCEAN,NeroPlayerTheme.VIOLET,NeroPlayerTheme.GOLD,NeroPlayerTheme.CAFE,NeroPlayerTheme.RUBY,NeroPlayerTheme.ICE->NeroStudioCategory.CLASSIC
    NeroPlayerTheme.OBSIDIAN,NeroPlayerTheme.SAPPHIRE,NeroPlayerTheme.ROSE->NeroStudioCategory.LUXURY
    NeroPlayerTheme.EMERALD,NeroPlayerTheme.CYBER,NeroPlayerTheme.CRIMSON,NeroPlayerTheme.SUNSET->NeroStudioCategory.NEON
    NeroPlayerTheme.TITANIUM,NeroPlayerTheme.PHANTOM->NeroStudioCategory.MINIMAL
    NeroPlayerTheme.CHAMELEON,NeroPlayerTheme.CUSTOM->NeroStudioCategory.DYNAMIC
}
internal fun neroStudioThemes(category:NeroStudioCategory,favorites:Set<String>):List<NeroPlayerTheme>{
    val all=NeroPlayerTheme.entries.toList()
    return when(category){
        NeroStudioCategory.ALL->all
        NeroStudioCategory.FAVORITES->all.filter{it.name in favorites}
        else->all.filter{neroStudioCategory(it)==category}
    }
}
@Composable internal fun NeroStudioSelector(uid:String,enabled:Boolean){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val effective=LocalNeroStudioSettings.current
    var selected by remember(uid){mutableStateOf(effectivePlayerTheme(PlayerAppearanceStore.read(context,uid),true))}
    var config by remember(uid){mutableStateOf(NeroStudioStore.read(context,uid,selected))}
    var preview by remember(uid){mutableStateOf(selected)}
    var draftPrimary by remember(uid){mutableLongStateOf(config.customPrimary)}
    var draftSecondary by remember(uid){mutableLongStateOf(config.customSecondary)}
    val previewConfig=config.copy(customPrimary=draftPrimary,customSecondary=draftSecondary)
    var category by remember(uid){mutableStateOf(NeroStudioCategory.ALL)}
    var busy by remember(uid){mutableStateOf(false)}
    var notice by remember(uid){mutableStateOf<String?>(null)}
    fun active()=enabled&&NeroStudioStore.active(uid)
    fun save(next:NeroStudioSettings){
        if(!active()||busy)return
        try{NeroStudioStore.write(context,uid,next);config=next}
        catch(_:Exception){notice="Não foi possível salvar a preferência."}
    }
    Text("NERO Studio 2.0",fontSize=20.sp,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
    Text("Signature Collection · escolha, experimente e aplique. Temas exclusivos exigem Premium verificado.",fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
    LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        items(NeroStudioCategory.entries){c->FilterChip(selected=category==c,onClick={category=c},label={Text(c.label)})}
    }
    val choices=neroStudioThemes(category,config.favorites)
    if(choices.isEmpty())Text("Marque a estrela de um tema para encontrá-lo aqui.",style=MaterialTheme.typography.bodySmall)
    choices.chunked(2).forEach{pair->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            pair.forEach{theme->
                val colors=previewConfig.palette(theme)
                Card(onClick={preview=theme;notice=null},enabled=enabled&&!busy,modifier=Modifier.weight(1f).border(if(preview==theme)2.dp else 1.dp,Color(colors.primary).copy(alpha=if(preview==theme)1f else .45f),RoundedCornerShape(14.dp)),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=Color(colors.panel))){
                    Column(Modifier.padding(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.size(18.dp).background(Color(colors.primary),RoundedCornerShape(4.dp)))
                            Spacer(Modifier.width(4.dp))
                            Box(Modifier.size(18.dp).background(Color(colors.secondary),RoundedCornerShape(4.dp)))
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick={save(config.copy(favorites=if(theme.name in config.favorites)config.favorites-theme.name else config.favorites+theme.name))},enabled=enabled&&!busy,modifier=Modifier.size(32.dp)){
                                Icon(if(theme.name in config.favorites)Icons.Default.Star else Icons.Default.StarBorder,if(theme.name in config.favorites)"Remover tema favorito" else "Favoritar tema",tint=Color(colors.primary),modifier=Modifier.size(20.dp))
                            }
                        }
                        Text(theme.label,color=Color(colors.primary),fontSize=13.sp,fontWeight=FontWeight.Bold,minLines=2,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(if(theme.free)"Gratuito" else "Premium",fontSize=11.sp,color=Color.White)
                        if(theme==effective.theme)Text("Ativo",fontSize=11.sp,color=Color(colors.secondary))
                        else if(theme==selected)Text("Preferido",fontSize=11.sp,color=Color(colors.secondary))
                    }
                }
            }
            if(pair.size==1)Spacer(Modifier.weight(1f))
        }
    }
    HorizontalDivider()
    Text("Prévia · "+preview.label,fontWeight=FontWeight.Bold)
    val palette=previewConfig.palette(preview)
    Column(Modifier.fillMaxWidth().background(Color(palette.background),RoundedCornerShape(16.dp)).border(1.dp,Color(palette.primary),RoundedCornerShape(16.dp)).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("NERO MUSIC",color=Color(palette.primary),fontWeight=FontWeight.Bold)
        Text(preview.description,color=Color.White,fontSize=12.sp)
        LinearProgressIndicator(progress={.42f},modifier=Modifier.fillMaxWidth(),color=Color(palette.primary),trackColor=Color(palette.panel))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
            Icon(Icons.Default.SkipPrevious,null,tint=Color(palette.secondary))
            Icon(Icons.Default.Replay10,null,tint=Color(palette.primary))
            Box(Modifier.size(44.dp).background(Color(palette.primary),RoundedCornerShape(50)),contentAlignment=Alignment.Center){Icon(Icons.Default.PlayArrow,null,tint=Color.Black)}
            Icon(Icons.Default.Forward10,null,tint=Color(palette.primary))
            Icon(Icons.Default.SkipNext,null,tint=Color(palette.secondary))
        }
    }
    if(preview==NeroPlayerTheme.CUSTOM){
        Text("Cor principal",style=MaterialTheme.typography.labelMedium)
        NeroStudioSwatches(draftPrimary){color->draftPrimary=color}
        Text("Cor secundária",style=MaterialTheme.typography.labelMedium)
        NeroStudioSwatches(draftSecondary){color->draftSecondary=color}
        Text("As cores personalizadas só são aplicadas com Premium.",style=MaterialTheme.typography.bodySmall)
    }
    if(preview==NeroPlayerTheme.CHAMELEON)Text("A prévia é ilustrativa; a cor real vem da capa atual, somente no player.",style=MaterialTheme.typography.bodySmall)
    Button(enabled=enabled&&!busy,onClick={
        if(active()){
            val requested=preview
            val next=if(requested==NeroPlayerTheme.CUSTOM)config.copy(theme=requested,customPrimary=draftPrimary,customSecondary=draftSecondary)else config.copy(theme=requested)
            busy=true;notice=null
            scope.launch{
                try{
                    if(requested.free||verifiedPremium(context,uid)){
                        if(active()){NeroStudioStore.write(context,uid,next,applyTheme=true);config=next;selected=requested;notice="Tema salvo neste aparelho."}
                    }else notice="Tema exclusivo: Premium ativo necessário. Os temas gratuitos continuam disponíveis."
                }catch(e:CancellationException){throw e}catch(_:Exception){notice="Não foi possível aplicar o tema."}
                finally{busy=false}
            }
        }
    },modifier=Modifier.fillMaxWidth()){Text(if(preview.free)"Aplicar tema" else "Aplicar tema Premium")}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    notice?.let{Text(it,style=MaterialTheme.typography.bodySmall)}
    HorizontalDivider()
    Text("Personalização do player",fontWeight=FontWeight.Bold)
    NeroStudioToggle("Tema em todo o aplicativo",config.global,enabled&&!busy){save(config.copy(global=it))}
    Text("Desative para usar o tema apenas no player. Chameleon sempre fica no player.",style=MaterialTheme.typography.bodySmall)
    NeroStudioToggle("Modo econômico",config.eco,enabled&&!busy){save(config.copy(eco=it))}
    NeroStudioToggle("Iluminação ambiente",config.atmosphere,enabled&&!busy&&!config.eco){save(config.copy(atmosphere=it))}
    NeroStudioToggle("Ondas decorativas",config.bars,enabled&&!busy&&!config.eco){save(config.copy(bars=it))}
    Text("Modo econômico reduz efeitos visuais; as ondas são decorativas e não capturam áudio.",style=MaterialTheme.typography.bodySmall)
}
@Composable private fun NeroStudioToggle(label:String,value:Boolean,enabled:Boolean,onChange:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(label,modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
        Switch(checked=value,onCheckedChange=onChange,enabled=enabled)
    }
}
@Composable private fun NeroStudioSwatches(selected:Long,onChange:(Long)->Unit){
    LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        items(neroCustomColors,key={it}){color->
            IconButton(onClick={onChange(color)},modifier=Modifier.size(42.dp).background(Color(color),RoundedCornerShape(8.dp)).border(if(color==selected)3.dp else 1.dp,Color.White,RoundedCornerShape(8.dp))){
                if(color==selected)Icon(Icons.Default.Check,"Cor selecionada",tint=Color.Black)
                else Icon(Icons.Default.Palette,"Selecionar cor "+color.toString(16).takeLast(6),tint=Color.Black,modifier=Modifier.size(16.dp))
            }
        }
    }
}
