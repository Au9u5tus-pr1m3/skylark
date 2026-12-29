package com.prajwal.skylark.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.prajwal.skylark.net.Archives
import com.prajwal.skylark.net.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class NowPlaying(
    val concertId: String,
    val artist: String,
    val track: String,
    val index: Int,
    val count: Int,
    val playing: Boolean,
    val loading: Boolean,
    val error: String? = null,
)

/** Plays Internet Archive concerts through [ConcertService]. Keep one for the whole app and call it from the main thread. */
class ConcertPlayer(context: Context, private val archives: Archives) {
    private val context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val state = MutableStateFlow<NowPlaying?>(null)
    val now: StateFlow<NowPlaying?> = state.asStateFlow()

    private var controller: MediaController? = null
    private var starting: Job? = null

    /** The concert whose tracks are in the queue, which lags behind [now] while the next one is being fetched. */
    private var queued: String? = null

    fun play(concertId: String, artist: String) {
        if (state.value?.concertId == concertId) {
            if (starting?.isActive == true) return
            if (queued == concertId) return resume()
        }
        starting?.cancel()
        queued = null
        controller?.pause()
        state.value = NowPlaying(concertId, artist, track = "", index = 0, count = 0, playing = false, loading = true)
        starting = scope.launch {
            try {
                val tracks = archives.tracks(concertId).ifEmpty { throw NoTracks() }
                val player = controller ?: connect().also { controller = it }
                player.setMediaItems(tracks.mapIndexed { i, t -> mediaItem(concertId, artist, i, t) })
                player.prepare()
                player.play()
                queued = concertId
                publish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ConcertPlayer", "Couldn't start $concertId", e)
                val message = when (e) {
                    is NoTracks -> "This concert has no recordings that can be played here."
                    is IOException -> "Couldn't reach the Internet Archive. Check your connection."
                    else -> "This concert couldn't be played."
                }
                state.value = state.value?.copy(loading = false, error = message)
            }
        }
    }

    fun toggle() {
        val current = state.value ?: return
        val player = controller
        if (queued == null || player == null) return play(current.concertId, current.artist)
        if (player.playWhenReady && player.playbackState in listOf(Player.STATE_READY, Player.STATE_BUFFERING)) player.pause() else resume()
    }

    fun next() = move { seekToNextMediaItem() }

    /** Goes back to the start of the track first, then to the one before, as music players do. */
    fun previous() = move { seekToPrevious() }

    fun stop() {
        starting?.cancel()
        queued = null
        state.value = null
        controller?.run { stop(); clearMediaItems(); release() }
        controller = null
        context.stopService(Intent(context, ConcertService::class.java))
    }

    private fun move(step: Player.() -> Unit) {
        val player = controller ?: return
        if (queued == null) return
        player.step()
        if (player.playbackState == Player.STATE_IDLE) resume()
    }

    private fun resume() {
        val player = controller ?: return
        when (player.playbackState) {
            Player.STATE_IDLE -> player.prepare()
            Player.STATE_ENDED -> player.seekToDefaultPosition(0)
        }
        player.play()
    }

    private fun publish() {
        val player = controller ?: return
        val current = state.value ?: return
        if (queued != current.concertId) return
        val error = player.playerError
        state.value = current.copy(
            track = player.mediaMetadata.title?.toString().orEmpty(),
            index = player.currentMediaItemIndex,
            count = player.mediaItemCount,
            playing = player.isPlaying,
            loading = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING,
            error = when {
                error == null -> null
                error.isConnection -> "Lost the connection to the Internet Archive."
                else -> "This track couldn't be played."
            },
        )
    }

    private fun mediaItem(concertId: String, artist: String, index: Int, track: Track) = MediaItem.Builder()
        .setMediaId("$concertId/$index")
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse(track.url)).build())
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(track.title).setArtist(artist).setTrackNumber(index + 1)
                .setArtworkUri(Uri.parse("https://archive.org/services/img/$concertId")).build(),
        ).build()

    private suspend fun connect(): MediaController {
        val pending = MediaController.Builder(context, SessionToken(context, ComponentName(context, ConcertService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(gone: MediaController) {
                    if (controller !== gone) return
                    controller = null
                    queued = null
                    state.value = state.value?.copy(playing = false, loading = false)
                }
            }).buildAsync()
        val connected = suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { MediaController.releaseFuture(pending) }
            pending.addListener({
                if (cont.isActive) runCatching { pending.get() }.fold(cont::resume, cont::resumeWithException)
            }, ContextCompat.getMainExecutor(context))
        }
        connected.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = publish()
        })
        return connected
    }

    private class NoTracks : Exception()
}
