package br.com.timachado.neromusic

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

internal enum class Vibe(val label:String, val styles:Set<String>, val words:Set<String>) {
    MORNING("Começando o dia", setOf("Pop Brasil","MPB","Gospel","Reggae"),setOf("dia","sol","luz")),
    GYM("Treino",setOf("Rock","Funk","Trap","Eletrônica","Metal","House"),setOf("treino","dance","remix")),
    ROAD("Na estrada",setOf("Sertanejo","Rock nacional","Country","Pop internacional"),setOf("estrada","viagem")),
    PARTY("Resenha",setOf("Pagode","Samba","Forró","Piseiro","Axé","Brega funk"),setOf("festa","resenha","roda")),
    LOVE("Romance",setOf("R&B","Soul","Bossa nova","Pagode"),setOf("amor","beijo","paixao","love")),
    HEART("Hoje eu vou sofrer",setOf("Arrocha","Brega","Sertanejo"),setOf("saudade","sofrer","adeus","choro")),
    NIGHT("Madrugada",setOf("Jazz","Lo-fi","Blues","MPB","Clássica"),setOf("noite","lua","acustico")),
    NEW("Descobertas",emptySet(),emptySet())
}

internal fun momentVibe(hour:Int,weekend:Boolean) = when(hour) {
    in 5..10 -> Vibe.MORNING
    in 11..16 -> if(weekend) Vibe.PARTY else Vibe.ROAD
    in 17..19 -> if(weekend) Vibe.PARTY else Vibe.GYM
    in 20..22 -> Vibe.LOVE
    else -> Vibe.NIGHT
}

internal fun vibeTracks(mode:Vibe, saved:List<NativeMusicHit>, fresh:List<NativeMusicHit>,
    hidden:Set<String>, seed:Long):List<NativeMusicHit> {
    val known=saved.mapTo(hashSetOf()){it.id}
    val pool=if(mode==Vibe.NEW) fresh.filterNot{it.id in known} else saved+fresh
    val genres=mutableMapOf<String,List<String>>()
    val scored=pool.distinctBy{it.id}.filter{it.id !in hidden && "youtube:"+it.id !in hidden && it.title.isNotBlank()}
        .map { song ->
            val matches=mode!=Vibe.NEW && genres.getOrPut(song.artist){
                neroContinuityGenres(song.artist).map{it.label}
            }.any{it in mode.styles}
            val words=genreKey(song.title).split(' ').any{it in mode.words}
            song to ((if(matches) 2 else 0)+(if(words) 3 else 0))
        }
    val ordered=scored.shuffled(kotlin.random.Random(seed)).sortedByDescending{it.second}
    val buckets=ordered.groupBy{genreKey(it.first.artist)}.values.map{it.iterator()}
    val result=mutableListOf<NativeMusicHit>()
    while(result.size<20) {
        val before=result.size
        for(bucket in buckets) if(bucket.hasNext() && result.size<20) result+=bucket.next().first
        if(before==result.size) break
    }
    return result
}

private fun nowVibe():Vibe {
    val clock=Calendar.getInstance()
    return momentVibe(clock.get(Calendar.HOUR_OF_DAY),clock.get(Calendar.DAY_OF_WEEK) in listOf(Calendar.SATURDAY,Calendar.SUNDAY))
}

@Composable internal fun NeroVibeShelf(saved:List<NativeMusicHit>, fresh:List<NativeMusicHit>,
    hidden:Set<String>, day:Long, canPlay:Boolean, onQueue:(List<MediaItem>,Int)->Unit) {
    if(saved.isEmpty() && fresh.isEmpty())return
    var suggested by remember{mutableStateOf(nowVibe())}
    LaunchedEffect(Unit){while(true){delay(60000);suggested=nowVibe()}}
    var manual by remember{mutableStateOf<Vibe?>(null)}
    val mode=manual?:suggested
    var turn by remember(mode){mutableIntStateOf(0)}
    val modes=listOf(suggested)+(Vibe.entries-suggested)
    HorizontalDivider()
    Text("NERO Vibe",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
    Text("Agora • "+suggested.label,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
    LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        items(modes,key={it.name}){v->
            FilterChip(selected=mode==v,onClick={manual=if(v==suggested)null else v},label={Text(v.label)})
        }
    }
    key(saved,fresh,hidden,mode,day,turn){
        val tracks by produceState<List<NativeMusicHit>?>(null){
            value=withContext(Dispatchers.Default){vibeTracks(mode,saved,fresh,hidden,day+turn)}
        }
        val rows=tracks
        if(rows==null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if(rows.isEmpty()) Text("Ainda não há faixas para este mix. Atualize as recomendações.",style=MaterialTheme.typography.bodySmall)
        else {
            Text(mode.label+" · "+rows.size+" faixas",fontWeight=FontWeight.Bold)
            Text(rows.take(3).joinToString("  •  "){it.title},maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Button(enabled=canPlay,onClick={
                    onQueue(rows.map{it.queueItem()}.withOrigin(PlaybackOrigin("mix","NERO Vibe · "+mode.label,"")),0)
                }){Text("Tocar mix")}
                TextButton(enabled=rows.size>1,onClick={turn++}){Text("Variar mix")}
            }
        }
    }
    HorizontalDivider()
}
