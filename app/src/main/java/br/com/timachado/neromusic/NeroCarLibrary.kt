package br.com.timachado.neromusic

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@UnstableApi
internal class NeroCarLibrary(private val context:Context,private val scope:CoroutineScope):MediaLibrarySession.Callback{
    private val root="nero-car-root"
    private val recentRoot="nero-resume-root"
    private val resumeId="nero-resume-last"
    private val local="nero-car-local"
    private val offline="nero-car-offline"
    private val favorites="nero-car-favorites"
    private data class AudioBeforeVideo(val item:MediaItem,val index:Int,val position:Long,val requested:Boolean)
    private var audioBeforeVideo:AudioBeforeVideo?=null
    private fun own(controller:MediaSession.ControllerInfo)=controller.uid==android.os.Process.myUid()
    private fun trusted(controller:MediaSession.ControllerInfo)=own(controller)||controller.isTrusted
    override fun onConnect(session:MediaSession,controller:MediaSession.ControllerInfo):MediaSession.ConnectionResult{
        if(!trusted(controller))return MediaSession.ConnectionResult.reject()
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(NeroPlaybackAccess.sessionCommands())
            .setAvailablePlayerCommands(NeroPlaybackAccess.commands())
            .build()
    }
    override fun onPlayerCommandRequest(session:MediaSession,controller:MediaSession.ControllerInfo,playerCommand:Int):Int{
        if(playerCommand==androidx.media3.common.Player.COMMAND_SET_SPEED_AND_PITCH&&
            (TogetherFollowerPlayback.owns(session.player)||session.player.currentMediaItem?.isNeroVideo()==true))
            return SessionError.ERROR_PERMISSION_DENIED
        if(!trusted(controller)||!neroPlaybackCommandAllowed(NeroPlaybackAccess.allowed(),playerCommand))
            return SessionError.ERROR_PERMISSION_DENIED
        if(playerCommand==androidx.media3.common.Player.COMMAND_PLAY_PAUSE&&session.player.playWhenReady){
            val p=session.player
            p.currentMediaItem?.takeUnless{it.isNeroVideo()}?.let{
                NeroPauseOrigin.record(NeroHandoffTarget(it.mediaId,p.currentMediaItemIndex),
                    android.os.SystemClock.elapsedRealtime(),own(controller))
            }
        }
        return androidx.media3.session.SessionResult.RESULT_SUCCESS
    }
    override fun onCustomCommand(session:MediaSession,controller:MediaSession.ControllerInfo,customCommand:androidx.media3.session.SessionCommand,args:android.os.Bundle):ListenableFuture<androidx.media3.session.SessionResult>{
        val result=when{
            !trusted(controller)->SessionError.ERROR_PERMISSION_DENIED
            customCommand==NeroMediaActions.favorite->if(NeroMediaActions.toggle(context,session.player.currentMediaItem))androidx.media3.session.SessionResult.RESULT_SUCCESS else SessionError.ERROR_BAD_VALUE
            customCommand==NeroMediaActions.switchVideo->{
                // This narrowly scoped command cannot seek to a user-provided position or select a different track.
                val p=session.player
                val item=p.currentMediaItem
                val index=p.currentMediaItemIndex
                val target=args.getBoolean("video")
                val quality=args.getInt("quality",0)
                if(!own(controller))SessionError.ERROR_PERMISSION_DENIED
                else if(item==null||item.mediaId!=args.getString("mediaId")||index !in 0 until p.mediaItemCount||
                    quality !in listOf(0,360,480,720,1080)||p.isPlayingAd||TogetherFollowerPlayback.owns(p)||
                    !p.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)||
                    !p.isCommandAvailable(Player.COMMAND_SEEK_TO_MEDIA_ITEM))SessionError.ERROR_BAD_VALUE
                else {
                    val wasVideo=item.isNeroVideo()
                    val saved=audioBeforeVideo?.takeIf{it.index==index&&it.item.mediaId==item.mediaId&&wasVideo}
                    val replacement=if(!target&&saved!=null)saved.item else item.withVideoMode(target,quality)
                    if(replacement==null||replacement.mediaId!=item.mediaId)SessionError.ERROR_BAD_VALUE
                    else if(wasVideo==target&&(!target||item.videoQuality()==quality))androidx.media3.session.SessionResult.RESULT_SUCCESS
                    else {
                        val failed=p.playerError!=null
                        val position=if(wasVideo&&!target)neroVideoReturnPosition(p.contentPosition,p.contentDuration,saved?.position,failed)
                            else p.contentPosition.coerceAtLeast(0L)
                        val resume=if(wasVideo&&!target)neroVideoReturnShouldPlay(p.playWhenReady,failed,saved?.requested==true)
                            else neroVideoSwitchShouldPlay(wasVideo,target,p.playWhenReady)
                        if(!wasVideo&&target)audioBeforeVideo=AudioBeforeVideo(item,index,position,p.playWhenReady)
                        // Preserve the exact audio item and untouched queue entries rather
                        // than stopping and rebuilding the entire playlist. No permission
                        // change or retries of a source that has refused access.
                        p.pause()
                        p.replaceMediaItem(index,replacement)
                        p.seekTo(index,position)
                        if(p.playbackState==Player.STATE_IDLE)p.prepare()
                        p.playWhenReady=resume
                        if(!target)audioBeforeVideo=null
                        androidx.media3.session.SessionResult.RESULT_SUCCESS
                    }
                }
            }
            customCommand==NeroMediaActions.repeat&&!NeroPlaybackAccess.allowed()->SessionError.ERROR_PERMISSION_DENIED
            customCommand==NeroMediaActions.repeat->{
                val p=session.player
                if(p.currentMediaItem==null)SessionError.ERROR_BAD_VALUE else{
                    p.repeatMode=when(p.repeatMode){androidx.media3.common.Player.REPEAT_MODE_OFF->androidx.media3.common.Player.REPEAT_MODE_ALL;androidx.media3.common.Player.REPEAT_MODE_ALL->androidx.media3.common.Player.REPEAT_MODE_ONE;else->androidx.media3.common.Player.REPEAT_MODE_OFF}
                    androidx.media3.session.SessionResult.RESULT_SUCCESS
                }
            }
            else->SessionError.ERROR_NOT_SUPPORTED
        }
        return Futures.immediateFuture(androidx.media3.session.SessionResult(result))
    }
    private fun folder(id:String,title:String)=MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false).build()).build()
    private fun folders()=listOf(folder(local,"Músicas do aparelho"),folder(offline,"Downloads"),folder(favorites,"Favoritos offline"))
    private fun browseItem(item:MediaItem)=MediaItem.Builder().setMediaId(item.mediaId)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(item.mediaMetadata.title).setArtist(item.mediaMetadata.artist)
            .setAlbumTitle(item.mediaMetadata.albumTitle).setIsBrowsable(false).setIsPlayable(true).build()).build()
    private data class Catalog(val local:List<MediaItem>,val offline:List<MediaItem>,val favorites:List<MediaItem>){
        val all get()=(local+offline).distinctBy{it.mediaId}
    }
    private suspend fun catalog():Catalog{
        val permission=if(Build.VERSION.SDK_INT>=33)Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        val device=if(ContextCompat.checkSelfPermission(context,permission)==PackageManager.PERMISSION_GRANTED)
            runCatching{loadTracks(context).take(1500).map{it.mediaItem()}}.getOrDefault(emptyList()) else emptyList()
        val saved=(downloaded(context).map{it.item(Uri.fromFile(audioFile(context,it)))}+
            nativeOfflineTracks(context).map{it.item(context)}).distinctBy{it.mediaId}.take(1500)
        val liked=context.getSharedPreferences("nero_library",0).getStringSet("favorites",emptySet()).orEmpty()+
            runCatching{readOnlineFavorites(context).map{it.id}}.getOrDefault(emptyList())
        return Catalog(device,saved,(device+saved).filter{it.mediaId in liked}.distinctBy{it.mediaId})
    }
    private suspend fun resume():Pair<MediaItem,Long>?{
        val record=NeroResumeStore.read(context)?:return null
        val item=when{
            record.id.startsWith("youtube:")&&NativeMusicCatalog.enabled->musicHitFromRef(OnlineRef(record.id,record.title,record.artist))?.queueItem()
            record.open!=null->record.open.let{audio->
                val copy=downloaded(context).firstOrNull{it==audio}
                audio.item(if(copy!=null)Uri.fromFile(audioFile(context,copy))else Uri.parse(audio.url))
            }
            else->catalog().all.firstOrNull{it.mediaId==record.id&&it.mediaMetadata.title?.toString()==record.title&&it.mediaMetadata.artist?.toString().orEmpty()==record.artist}
        }?:return null
        return item to record.position
    }
    private fun recentItem(item:MediaItem)=browseItem(item).buildUpon().setMediaId(resumeId)
        .setMediaMetadata(browseItem(item).mediaMetadata.buildUpon().setArtworkUri(item.mediaMetadata.artworkUri).build()).build()
    override fun onPlaybackResumption(mediaSession:MediaSession,controller:MediaSession.ControllerInfo):ListenableFuture<MediaSession.MediaItemsWithStartPosition>{
        if(!trusted(controller))return Futures.immediateFailedFuture(SecurityException("Controller not authorized"))
        return async{
            val (item,position)=resume()?:throw IllegalStateException("No saved audio")
            MediaSession.MediaItemsWithStartPosition(listOf(item),0,position)
        }
    }
    override fun onSetMediaItems(mediaSession:MediaSession,controller:MediaSession.ControllerInfo,mediaItems:List<MediaItem>,startIndex:Int,startPositionMs:Long):ListenableFuture<MediaSession.MediaItemsWithStartPosition>{
        if(trusted(controller)&&mediaItems.size==1&&mediaItems.first().mediaId==resumeId)return onPlaybackResumption(mediaSession,controller)
        val original=super.onSetMediaItems(mediaSession,controller,mediaItems,startIndex,startPositionMs)
        return Futures.transform(original,{ result->
            val resolved=requireNotNull(result)
            if(NeroPlaybackAccess.allowed()||resolved.mediaItems.isEmpty())resolved
            else MediaSession.MediaItemsWithStartPosition(resolved.mediaItems,
                neroPlaybackStartIndex(resolved.mediaItems.size,resolved.startIndex,false),0L)
        },java.util.concurrent.Executor{it.run()})
    }
    private fun <T> async(block:suspend ()->T):ListenableFuture<T>{
        val future=SettableFuture.create<T>()
        val job=scope.launch(Dispatchers.IO){
            try{if(!future.isCancelled)future.set(block())}
            catch(e:CancellationException){future.cancel(false);throw e}
            catch(e:Exception){future.setException(e)}
        }
        future.addListener({if(future.isCancelled)job.cancel()},java.util.concurrent.Executor{it.run()})
        return future
    }
    override fun onGetLibraryRoot(session:MediaLibrarySession,browser:MediaSession.ControllerInfo,params:LibraryParams?):ListenableFuture<LibraryResult<MediaItem>> =
        Futures.immediateFuture(if(trusted(browser))LibraryResult.ofItem(folder(if(params?.isRecent==true)recentRoot else root,"NERO Music"),params)else LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
    override fun onGetChildren(session:MediaLibrarySession,browser:MediaSession.ControllerInfo,parentId:String,page:Int,pageSize:Int,params:LibraryParams?):ListenableFuture<LibraryResult<ImmutableList<MediaItem>>>{
        if(!trusted(browser))return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        if(page<0||pageSize<=0||parentId !in setOf(root,local,offline,favorites,recentRoot))return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
        return async{
            val rows=if(parentId==recentRoot)listOfNotNull(resume()?.first?.let(::recentItem)) else if(parentId==root)folders() else catalog().let{data->when(parentId){local->data.local;offline->data.offline;else->data.favorites}.map(::browseItem)}
            val start=(page.toLong()*pageSize).coerceAtMost(rows.size.toLong()).toInt()
            val end=(start.toLong()+pageSize).coerceAtMost(rows.size.toLong()).toInt()
            LibraryResult.ofItemList(rows.subList(start,end),params)
        }
    }
    override fun onGetItem(session:MediaLibrarySession,browser:MediaSession.ControllerInfo,mediaId:String):ListenableFuture<LibraryResult<MediaItem>>{
        if(!trusted(browser))return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED))
        return async{
            val item=if(mediaId==resumeId)resume()?.first?.let(::recentItem) else (listOf(folder(root,"NERO Music"))+folders()).firstOrNull{it.mediaId==mediaId}
                ?:catalog().all.firstOrNull{it.mediaId==mediaId}?.let(::browseItem)
            if(item==null)LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)else LibraryResult.ofItem(item,null)
        }
    }
    override fun onAddMediaItems(mediaSession:MediaSession,controller:MediaSession.ControllerInfo,mediaItems:List<MediaItem>):ListenableFuture<List<MediaItem>>{
        if(trusted(controller)&&mediaItems.size==1&&mediaItems.first().mediaId==resumeId)return async{listOf(resume()?.first?:throw IllegalStateException("No saved audio"))}
        if(own(controller))return Futures.immediateFuture(mediaItems)
        if(!trusted(controller)||mediaItems.size>1500)return Futures.immediateFailedFuture(SecurityException("Controller not authorized"))
        // Never accept arbitrary external URIs. Resolve only known playable IDs.
        return async{
            val available=catalog().all.associateBy{it.mediaId}
            mediaItems.flatMap{request->
                val exact=available[request.mediaId]
                if(exact!=null)listOf(exact)else{
                    val query=request.requestMetadata.searchQuery?.trim()?.take(120).orEmpty()
                    if(query.isBlank())throw IllegalArgumentException("Unknown media item")
                    val matches=available.values.filter{item->
                        val metadata=item.mediaMetadata
                        listOf(metadata.title,metadata.artist,metadata.albumTitle).any{it?.toString()?.contains(query,true)==true}||
                            (metadata.title.toString()+" "+metadata.artist.toString()).contains(query,true)
                    }.sortedByDescending{it.mediaMetadata.title?.toString()?.equals(query,true)==true}.take(50)
                    if(matches.isEmpty())throw IllegalArgumentException("No offline search matches")
                    matches
                }
            }.distinctBy{it.mediaId}.take(1500)
        }
    }
}
