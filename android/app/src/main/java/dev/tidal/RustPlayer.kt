@file:OptIn(UnstableApi::class)

package dev.tidal

import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.*
import androidx.media3.common.Player.Commands
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.*
import uniffi.tidal_android.Engine
import java.util.concurrent.Callable

class RustPlayer(
    private val io: ListeningExecutorService,
    private val beforePlay: () -> Boolean,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    @Volatile var engine: Engine? = null

    fun refresh() = invalidateState()

    fun withEngine(action: Engine.() -> Unit): ListenableFuture<*> = io.submit(Callable {
        runCatching { engine?.action() }.onFailure { android.util.Log.e("tidal", "command failed", it) }
    })

    override fun getState(): State {
        val commands = Commands.Builder().addAll(
            COMMAND_PLAY_PAUSE, COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_METADATA, COMMAND_GET_TIMELINE,
        ).build()
        val state = State.Builder().setAvailableCommands(commands)
        val snapshot = engine?.snapshot() ?: return state.build()
        val title = snapshot.title ?: return state.build()
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(snapshot.artist)
            .setArtworkUri(Uri.parse(snapshot.coverUrl))
            .build()
        // Placeholder neighbours make next/previous available; Rust owns the real queue.
        val items = listOf("prev", "current", "next").map {
            MediaItemData.Builder(it)
                .setMediaMetadata(meta)
                .setDurationUs(snapshot.durationMs.toLong() * 1000)
                .setIsSeekable(true)
                .build()
        }
        return state.setPlaylist(items)
            .setCurrentMediaItemIndex(1)
            .setContentPositionMs(snapshot.positionMs.toLong())
            .setPlaybackState(STATE_READY)
            .setPlayWhenReady(snapshot.playing, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> =
        if (!playWhenReady) withEngine { pause() }
        else if (beforePlay()) withEngine { play() }
        else Futures.immediateVoidFuture()

    override fun handleSeek(index: Int, positionMs: Long, command: Int): ListenableFuture<*> = withEngine {
        when (command) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> next()
            COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> prev()
            else -> if (index == 0) prev() else seek(positionMs.coerceAtLeast(0).toULong())
        }
    }
}
