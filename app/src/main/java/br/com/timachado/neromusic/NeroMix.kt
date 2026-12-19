package br.com.timachado.neromusic

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.*
import kotlin.math.abs

internal fun fadeWindow(seconds: Int, duration: Long): Long =
    if (seconds in 1..12 && duration >= 30000L) seconds * 1000L else 0L

internal fun mixFraction(position: Long, length: Long): Float =
    if (length <= 0L) 1f else (position.toFloat() / length).coerceIn(0f, 1f)

internal class NeroSoundOptions(context: Context) {
    val prefs = context.getSharedPreferences("nero_sound", Context.MODE_PRIVATE)
    @Volatile var normalize = prefs.getBoolean("level", false)
    @Volatile var audio = false
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class NeroMix(
    private val context: Context,
    private val player: ExoPlayer,
    private val sources: MediaSource.Factory,
    private val options: NeroSoundOptions,
    private val scope: CoroutineScope
) : Player.Listener {
    private val prefs = options.prefs
    private val playbackPrefs = context.getSharedPreferences("nero_playback", Context.MODE_PRIVATE)
    private var tail: ExoPlayer? = null
    private var job: Job? = null
    private var expected: MediaItem? = null
    private var origin: MediaItem? = null
    private var originalVolume = 1f
    private var mixing = false
    private var switching = false
    private var preload = false
    private var attempted = false
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { source, key ->
        if (source === playbackPrefs && key != null && key != "economical_streaming") return@OnSharedPreferenceChangeListener
        options.normalize = prefs.getBoolean("level", false)
        reset()
        update()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
        playbackPrefs.registerOnSharedPreferenceChangeListener(listener)
        player.addListener(this)
        update()
    }

    private fun next(): MediaItem? {
        val index = player.nextMediaItemIndex
        if (index !in 0 until player.mediaItemCount || index == player.currentMediaItemIndex) return null
        return player.getMediaItemAt(index)
    }

    private fun compatible(item: MediaItem?) = item?.localConfiguration != null && !item.isNeroVideo()
    private fun restricted() = TogetherFollowerPlayback.owns(player) || NeroSleepTimer.deadline.value != null ||
        player.repeatMode == Player.REPEAT_MODE_ONE || player.playbackParameters.speed != 1f ||
        player.playbackParameters.pitch != 1f || player.isPlayingAd || player.isCurrentMediaItemLive

    private fun update() {
        options.audio = compatible(player.currentMediaItem)
        val allowed = options.audio && !restricted() && compatible(next()) && !economicalStreaming(context)
        val enabled = allowed && player.isPlaying && player.playerError == null && prefs.getBoolean("preload", true)
        if (enabled != preload) {
            preload = enabled
            player.setPreloadConfiguration(if (enabled) ExoPlayer.PreloadConfiguration(5_000_000L)
                else ExoPlayer.PreloadConfiguration.DEFAULT)
        }
        if (!player.playWhenReady || player.playbackSuppressionReason != 0 || player.playerError != null ||
            player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
            reset()
            return
        }
        if (mixing) {
            if (player.currentMediaItem != expected || restricted()) reset()
            return
        }
        if (job != null && (next() != expected || origin != player.currentMediaItem)) reset()
        if (!allowed || !player.isPlaying || !player.isCurrentMediaItemSeekable) {
            reset()
            return
        }
        val window = fadeWindow(prefs.getInt("fade", 0), player.duration)
        if (window == 0L || job != null || attempted) return
        origin = player.currentMediaItem
        expected = next()
        job = scope.launch {
            try {
                delay((player.duration - player.currentPosition - window - 5000L).coerceAtLeast(1L))
                if (!valid() || player.duration - player.currentPosition < window + 250L) return@launch
                attempted = true
                // Stage only the outgoing tail. The session player keeps ownership of
                // the queue, shuffle order, audio focus and the entire incoming song.
                val target = player.duration - window
                val shadow = ExoPlayer.Builder(context, NeroSoundFactory(context) { options.normalize })
                    .setMediaSourceFactory(sources).build()
                tail = shadow
                shadow.volume = 0f
                shadow.setAudioAttributes(player.audioAttributes, false)
                shadow.setMediaItem(requireNotNull(origin), target)
                shadow.prepare()
                while (player.currentPosition < target) {
                    if (!valid() || shadow.playerError != null) return@launch
                    delay((target - player.currentPosition).coerceIn(10L, 100L))
                }
                if (!valid() || shadow.playbackState != Player.STATE_READY ||
                    abs(shadow.currentPosition - player.currentPosition) > 100L) return@launch
                shadow.play()
                delay(90L)
                if (!valid() || !shadow.isPlaying || abs(shadow.currentPosition - player.currentPosition) > 150L) return@launch
                originalVolume = player.volume
                mixing = true
                shadow.volume = originalVolume
                player.volume = 0f
                switching = true
                try { player.seekToNextMediaItem() } finally { switching = false }
                if (!mixing || player.currentMediaItem != expected) return@launch
                while (mixing && shadow.isPlaying && !restricted() && player.playWhenReady) {
                    val fraction = mixFraction(shadow.currentPosition - target, window)
                    shadow.volume = originalVolume * (1f - fraction)
                    player.volume = originalVolume * fraction
                    if (fraction >= 1f) break
                    delay(30L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Optional decoder unavailable. Never retry or restart the queue.
            } finally {
                if (job === coroutineContext[Job]) {
                    job = null
                    finish()
                    if (player.currentMediaItem != origin) { attempted = false; update() }
                }
            }
        }
    }

    private fun valid() = player.isPlaying && player.currentMediaItem == origin && next() == expected &&
        !restricted() && !economicalStreaming(context)

    private fun finish() {
        val restore = mixing
        mixing = false
        val old = tail
        tail = null
        old?.release()
        if (restore) player.volume = originalVolume
    }

    private fun reset() {
        val old = job
        job = null
        old?.cancel()
        finish()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) attempted = false
        if (switching) return
        if (events.contains(Player.EVENT_POSITION_DISCONTINUITY) && !(mixing && events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) && player.currentMediaItem == expected)) {
            reset()
            attempted = false
        }
        if (events.size() == 1 && events.contains(Player.EVENT_VOLUME_CHANGED)) return
        update()
    }

    fun close() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        playbackPrefs.unregisterOnSharedPreferenceChangeListener(listener)
        player.removeListener(this)
        reset()
    }
}
