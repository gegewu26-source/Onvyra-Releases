package com.constx.onvyra.ui.components.message

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.staticCompositionLocalOf
import com.constx.onvyra.data.media.MoviePlaybackSelection
import com.constx.onvyra.data.media.MovieSourceOption
import com.constx.onvyra.security.PrivateMediaAccess

internal val LocalChatVideoPlaybackRetention = staticCompositionLocalOf<ChatVideoPlaybackRetention?> { null }

internal data class RetainedVideoSelection(
    val originalUrl: String,
    val originalCatalogSourceId: String?,
    val movie: MoviePlaybackSelection?,
    val option: MovieSourceOption?,
)

internal class VideoPlaybackBinding(
    val controller: VideoPlaybackController,
    val restored: Boolean,
) : RememberObserver {
    override fun onRemembered() = Unit
    override fun onForgotten() = Unit // The owning card returns or releases playback in its disposal effect.
    override fun onAbandoned() = controller.release()
}

/** Only a single chat owns these paused players. Entries and their media buffers stay in memory. */
internal class ChatVideoPlaybackRetention {
    private class Entry(
        val controller: VideoPlaybackController,
        val selection: RetainedVideoSelection,
        val expire: Runnable,
    ) {
        fun accessAllowed(): Boolean {
            val source = controller.source ?: return false
            return PrivateMediaAccess.isAllowed(selection.originalCatalogSourceId, selection.originalUrl) &&
                PrivateMediaAccess.isAllowed(selection.movie?.item?.sourceId, source.url) &&
                source.audioUrl?.let { PrivateMediaAccess.isAllowed(url = it) } != false
        }
    }

    private val entries = LinkedHashMap<String, Entry>()
    private val handler = Handler(Looper.getMainLooper())
    private var closed = false

    fun selection(playbackId: String): RetainedVideoSelection? = eligibleEntry(playbackId)?.selection

    fun take(playbackId: String): VideoPlaybackController? {
        eligibleEntry(playbackId) ?: return null
        return remove(playbackId)?.controller
    }

    fun retain(playbackId: String, controller: VideoPlaybackController, selection: RetainedVideoSelection): Boolean {
        val expire = Runnable { discard(playbackId) }
        val entry = Entry(controller, selection, expire)
        if (closed || !entry.accessAllowed() || !controller.parkInlinePlayback()) return false
        discard(playbackId)
        entries[playbackId] = entry
        handler.postDelayed(expire, 45_000L)
        while (entries.size > 2) discard(entries.keys.first())
        return true
    }

    fun close() {
        closed = true
        entries.keys.toList().forEach(::discard)
    }

    private fun eligibleEntry(playbackId: String): Entry? {
        val entry = entries[playbackId] ?: return null
        if (!closed && !entry.controller.released && entry.controller.error == null && entry.accessAllowed()) return entry
        discard(playbackId)
        return null
    }

    private fun remove(playbackId: String): Entry? =
        entries.remove(playbackId)?.also { handler.removeCallbacks(it.expire) }

    private fun discard(playbackId: String) {
        remove(playbackId)?.controller?.release()
    }
}
