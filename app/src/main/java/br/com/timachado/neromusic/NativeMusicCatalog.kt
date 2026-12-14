package br.com.timachado.neromusic

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelInfo

// Personal debug build. Publicly accessible catalog only; no account credentials.
internal object NativeMusicCatalog{
    val enabled=true
    private val lock=Mutex()
    // Playback never queues behind background album, artist or search requests.
    private val playbackLock=Mutex()
    private var initialized=false
    private data class CachedSearch(val at:Long,val hits:List<NativeMusicHit>)
    private val searchCache=LinkedHashMap<String,CachedSearch>(32,0.75f,true)
    @Synchronized private fun initialize(){
        if(!initialized){NewPipe.init(NeroExtractorDownloader());initialized=true}
    }
    private fun idFromUrl(value:String):String?{
        val uri=Uri.parse(value)
        if(uri.scheme!="https"||uri.host !in setOf("www.youtube.com","youtube.com","music.youtube.com","m.youtube.com","youtu.be"))return null
        val id=if(uri.host=="youtu.be")uri.pathSegments.firstOrNull()else uri.getQueryParameter("v")
        return id?.takeIf{Regex("[A-Za-z0-9_-]{11}").matches(it)}
    }
    private fun bestArtwork(images:List<org.schabi.newpipe.extractor.Image>):String? =
        images.filter{image->
            val uri=Uri.parse(image.url)
            uri.scheme=="https"&&uri.userInfo==null&&(uri.host=="i.ytimg.com"||uri.host?.endsWith(".googleusercontent.com")==true||uri.host?.endsWith(".ggpht.com")==true)
        }.maxByOrNull{it.width.coerceAtLeast(0).toLong()*it.height.coerceAtLeast(0)}?.url

    suspend fun sharedTrackQuery(id:String):String = withContext(Dispatchers.IO){
        lock.withLock{
            require(Regex("[A-Za-z0-9_-]{11}").matches(id))
            initialize()
            val info=StreamInfo.getInfo(ServiceList.YouTube,"https://www.youtube.com/watch?v="+id)
            listOf(info.name.take(65),info.uploaderName.orEmpty().removeSuffix(" - Topic").take(34)).filter{it.isNotBlank()}.joinToString(" ").take(100)
        }
    }
    suspend fun search(query:String):List<NativeMusicHit> = withContext(Dispatchers.IO){
        lock.withLock{
            initialize()
            val term=query.trim().take(100);require(term.length>=3)
            val cacheKey=term.lowercase(java.util.Locale.ROOT)
            val cached=searchCache[cacheKey]
            val now=android.os.SystemClock.elapsedRealtime()
            if(cached!=null&&now-cached.at in 0L..900000L)return@withLock cached.hits
            val service=ServiceList.YouTube
            val handler=service.searchQHFactory.fromQuery(term,listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),"")
            val info=SearchInfo.getInfo(service,handler)
            val hits=info.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull{item->
                val id=idFromUrl(item.url)?:return@mapNotNull null
                val title=item.name.takeIf{it.isNotBlank()}?:return@mapNotNull null
                NativeMusicHit(id,title,item.uploaderName.orEmpty(),item.duration.coerceAtLeast(0)).also{NeroArtworkSources.record(id,bestArtwork(item.thumbnails));NeroTrackDurations.record("youtube:"+id,it.duration)}
            }.distinctBy{it.id}.take(30)
            // A transient empty catalog response must not poison retries for 15 minutes.
            if(hits.isNotEmpty())searchCache[cacheKey]=CachedSearch(android.os.SystemClock.elapsedRealtime(),hits)
            if(searchCache.size>32)searchCache.remove(searchCache.keys.first())
            hits
        }
    }

    suspend fun searchVideos(query:String):List<NativeMusicHit> = withContext(Dispatchers.IO){
        lock.withLock{
            initialize()
            val term=query.trim().take(100);require(term.length>=3)
            val key="videos:"+term.lowercase(java.util.Locale.ROOT)
            val now=android.os.SystemClock.elapsedRealtime()
            searchCache[key]?.let{if(now-it.at in 0L..900000L)return@withLock it.hits}
            val service=ServiceList.YouTube
            val handler=service.searchQHFactory.fromQuery(term,listOf(YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS),"")
            val rows=SearchInfo.getInfo(service,handler).relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull{item->
                val id=idFromUrl(item.url)?:return@mapNotNull null
                if(item.name.isBlank()||item.duration<=0)return@mapNotNull null
                NativeMusicHit(id,item.name,item.uploaderName.orEmpty(),item.duration).also{NeroArtworkSources.record(id,bestArtwork(item.thumbnails));NeroTrackDurations.record("youtube:"+id,it.duration)}
            }.distinctBy{it.id}.take(30)
            if(rows.isNotEmpty())searchCache[key]=CachedSearch(android.os.SystemClock.elapsedRealtime(),rows)
            if(searchCache.size>32)searchCache.remove(searchCache.keys.first())
            rows
        }
    }
    suspend fun resolveVideo(hit:NativeMusicHit,quality:Int=0):MediaItem = withContext(Dispatchers.IO){
        playbackLock.withLock{
            initialize()
            require(Regex("[A-Za-z0-9_-]{11}").matches(hit.id))
            val info=StreamInfo.getInfo(ServiceList.YouTube,"https://www.youtube.com/watch?v="+hit.id)
            require(info.duration>0)
            // Muxed MP4 only, for a single native media source with synchronized sound.
            val stream=info.videoStreams.filter{stream->
                val uri=Uri.parse(stream.content)
                stream.isUrl&&!stream.isVideoOnly&&stream.format==MediaFormat.MPEG_4&&stream.deliveryMethod==DeliveryMethod.PROGRESSIVE_HTTP&&
                    uri.scheme=="https"&&(uri.host=="googlevideo.com"||uri.host?.endsWith(".googlevideo.com")==true)
            }.let{rows->val cap=if(quality==0)720 else quality;rows.filter{it.height in 1..cap}.maxByOrNull{it.height}}
                ?:throw NeroCompatibleVideoUnavailable()
            MediaItem.Builder().setMediaId("youtube:"+hit.id).setUri(stream.content).build()
        }
    }
    // Resolve both tracks from the same catalog response, retaining existing HTTPS source restrictions.
    suspend fun resolveVideoPair(id:String,quality:Int):NeroVideoPair = withContext(Dispatchers.IO){
        playbackLock.withLock{
            initialize()
            require(Regex("[A-Za-z0-9_-]{11}").matches(id))
            val info=StreamInfo.getInfo(ServiceList.YouTube,"https://www.youtube.com/watch?v="+id)
            require(info.duration>0)
            fun allowed(content:String):Boolean{
                val uri=Uri.parse(content)
                return uri.scheme=="https"&&uri.userInfo==null&&uri.port in listOf(-1,443)&&
                    (uri.host=="googlevideo.com"||uri.host?.endsWith(".googlevideo.com")==true)
            }
            val video=(info.videoOnlyStreams+info.videoStreams).filter{stream->
                stream.isUrl&&stream.deliveryMethod==DeliveryMethod.PROGRESSIVE_HTTP&&
                    (stream.format==MediaFormat.MPEG_4||stream.format==MediaFormat.WEBM)&&allowed(stream.content)
            }.map{NeroVideoCandidate(it.content,it.height,it.isVideoOnly,it.format==MediaFormat.MPEG_4)}
            val audio=info.audioStreams.filter{stream->
                stream.isUrl&&stream.deliveryMethod==DeliveryMethod.PROGRESSIVE_HTTP&&
                    (stream.format==MediaFormat.M4A||stream.format==MediaFormat.WEBMA||stream.format==MediaFormat.WEBMA_OPUS)&&allowed(stream.content)
            }.map{NeroVideoAudioCandidate(it.content,it.averageBitrate,it.format==MediaFormat.M4A)}
            neroChooseVideoPair(video,audio,quality)?:throw NeroCompatibleVideoUnavailable()
        }
    }
    suspend fun suggestions(query:String):List<String> = withContext(Dispatchers.IO){
        initialize()
        val term=query.trim().take(100);require(term.length>=2)
        ServiceList.YouTube.suggestionExtractor.suggestionList(term)
            .map{it.trim().take(100)}.filter{it.isNotBlank()}.distinct().take(6)
    }
    suspend fun collections(query:String,kind:NativeCollectionKind):List<NativeCollection> = withContext(Dispatchers.IO){
        lock.withLock{
            initialize()
            val term=query.trim().take(100);require(term.length>=3)
            val filter=when(kind){
                NativeCollectionKind.ARTIST->YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS
                NativeCollectionKind.ALBUM->YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS
            }
            val service=ServiceList.YouTube
            val info=SearchInfo.getInfo(service,service.searchQHFactory.fromQuery(term,listOf(filter),""))
            info.relatedItems.mapNotNull{row->
                val credit=when(kind){
                    NativeCollectionKind.ARTIST->if(row is ChannelInfoItem)"" else return@mapNotNull null
                    NativeCollectionKind.ALBUM->if(row is PlaylistInfoItem)row.uploaderName.orEmpty() else return@mapNotNull null
                }
                val url=Uri.parse(row.url)
                if(url.scheme!="https"||url.host !in setOf("youtube.com","www.youtube.com","music.youtube.com","m.youtube.com")||row.name.isBlank())return@mapNotNull null
                val cover=bestArtwork(row.thumbnails)
                NativeCollection(row.url,row.name,credit,cover,kind)
            }.distinctBy{it.url}.take(20)
        }
    }
    suspend fun artistProfile(artist:String):ArtistProfile? = withContext(Dispatchers.IO){
        val name=nativeArtistKey(artist)
        if(name.length<3)return@withContext null
        val matches=collections(artist,NativeCollectionKind.ARTIST).filter{nativeArtistKey(it.title)==name}
        // Do not silently choose between homonymous channels.
        val match=matches.singleOrNull()?:return@withContext null
        lock.withLock{
            initialize()
            val info=try{ChannelInfo.getInfo(ServiceList.YouTube,match.url)}
                catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){return@withLock match.artwork?.let{ArtistProfile(match.title,it,"")}}
            if(nativeArtistKey(info.name)!=name)return@withLock null
            val avatar=bestArtwork(info.avatars)?:match.artwork
            ArtistProfile(info.name,avatar,info.description.orEmpty().trim().take(2400))
        }
    }
    suspend fun albumTracks(album:NativeCollection):List<NativeMusicHit> = withContext(Dispatchers.IO){
        lock.withLock{
            initialize()
            require(album.kind==NativeCollectionKind.ALBUM)
            val url=Uri.parse(album.url)
            val id=url.getQueryParameter("list").orEmpty()
            require(url.scheme=="https"&&url.host in setOf("youtube.com","www.youtube.com","music.youtube.com","m.youtube.com")&&Regex("[A-Za-z0-9_-]{8,100}").matches(id))
            PlaylistInfo.getInfo(ServiceList.YouTube,"https://www.youtube.com/playlist?list="+id).relatedItems.mapNotNull{item->
                val trackId=idFromUrl(item.url)?:return@mapNotNull null
                if(item.name.isBlank())return@mapNotNull null
                NativeMusicHit(trackId,item.name,item.uploaderName.orEmpty().ifBlank{album.credit},item.duration.coerceAtLeast(0)).also{NeroArtworkSources.record(trackId,bestArtwork(item.thumbnails));NeroTrackDurations.record("youtube:"+trackId,it.duration)}
            }.distinctBy{it.id}.take(30)
        }
    }
    suspend fun brazilChart():List<ChartSong> = withContext(Dispatchers.IO){
        lock.withLock{
            initialize()
            val info=PlaylistInfo.getInfo(ServiceList.YouTube,"https://www.youtube.com/playlist?list=PL4fGSI1pDJn7rGBE8kEC0CqTa1nMh9AKB")
            // Preserve source positions, even when a track cannot be displayed.
            val rows=info.relatedItems.toMutableList()
            var page=info.nextPage
            var requests=0
            while(rows.size<100&&page!=null&&requests<5){
                val next=PlaylistInfo.getMoreItems(ServiceList.YouTube,info.url,page)
                if(next.items.isEmpty())break
                rows.addAll(next.items)
                page=next.nextPage
                requests++
            }
            rows.take(100).mapIndexedNotNull{i,item->
                val id=idFromUrl(item.url)?:return@mapIndexedNotNull null
                if(item.name.isBlank())return@mapIndexedNotNull null
                ChartSong(i+1,id,item.name,item.uploaderName.orEmpty(),bestArtwork(item.thumbnails)?:"https://i.ytimg.com/vi/"+id+"/hqdefault.jpg","https://music.youtube.com/watch?v="+id)
            }.distinctBy{it.id}
        }
    }
    suspend fun durationSeconds(id:String):Long? = withContext(Dispatchers.IO){
        lock.withLock{
            require(Regex("[A-Za-z0-9_-]{11}").matches(id))
            NeroTrackDurations.durations.value["youtube:"+id]?.let{return@withLock it}
            initialize()
            StreamInfo.getInfo(ServiceList.YouTube,"https://www.youtube.com/watch?v="+id).duration.takeIf{it in 1..86400L}
        }
    }
    suspend fun resolve(hit:NativeMusicHit,economical:Boolean=false):MediaItem = withContext(Dispatchers.IO){
        playbackLock.withLock{
            initialize()
            require(Regex("[A-Za-z0-9_-]{11}").matches(hit.id))
            val info=StreamInfo.getInfo(ServiceList.YouTube,"https://www.youtube.com/watch?v="+hit.id)
            require(info.duration>0){"Faixa indisponível"}
            NeroTrackDurations.record("youtube:"+hit.id,info.duration)
            val candidates=info.audioStreams.filter{stream->
                val uri=Uri.parse(stream.content)
                stream.isUrl&&stream.deliveryMethod==DeliveryMethod.PROGRESSIVE_HTTP&&uri.scheme=="https"&&
                    (uri.host=="googlevideo.com"||uri.host?.endsWith(".googlevideo.com")==true)
            }
            val known=candidates.filter{it.averageBitrate>0}
            val stream=(if(economical)known.minByOrNull{it.averageBitrate}?:candidates.firstOrNull() else candidates.maxByOrNull{it.averageBitrate})?:error("Áudio indisponível nesta faixa")
            MediaItem.Builder().setMediaId("youtube:"+hit.id).setUri(stream.content)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(info.name.ifBlank{hit.title})
                    .setArtist(info.uploaderName.orEmpty().ifBlank{hit.artist})
                    .setArtworkUri(Uri.parse(hit.thumbnail)).build()).build()
        }
    }
}
