package com.aquanode.music.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.aquanode.music.App
import com.aquanode.music.library.Library
import com.aquanode.music.library.Track
import com.aquanode.music.ui.MainActivity
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The bridge between Android's media controls (lock screen, the Now Bar,
 * the notification, Bluetooth and headphone buttons) and the PlayerController.
 */
@OptIn(UnstableApi::class)
class EnginePlayer(looper: Looper, private val c: PlayerController) : SimpleBasePlayer(looper) {

    private fun itemData(t: Track, withArt: Boolean, durationSec: Double, tag: String = ""): MediaItemData {
        val meta = MediaMetadata.Builder()
            .setTitle(t.name)
            .setDisplayTitle(t.name)
            .setArtist(Library.folderLabel(t.folder))
            .apply { if (withArt) c.artwork?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
            .build()
        val item = MediaItem.Builder().setMediaId(t.path).setMediaMetadata(meta).build()
        return MediaItemData.Builder(t.path + tag)
            .setMediaItem(item)
            .setMediaMetadata(meta)
            .setIsSeekable(true)
            .setDurationUs(if (durationSec > 0) (durationSec * 1_000_000).toLong() else androidx.media3.common.C.TIME_UNSET)
            .build()
    }

    /** the controller changed something: ask again for the state */
    fun refresh() = invalidateState()

    override fun getState(): State {
        val s = c.state.value
        val cur = s.current
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_STOP,
            )
            .build()
        val b = State.Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(s.isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(
                when {
                    cur == null -> Player.STATE_IDLE
                    s.loading -> Player.STATE_BUFFERING
                    else -> Player.STATE_READY
                }
            )
        if (cur != null) {
            // the songs Previous and Next go to stand around this one, so the lock screen offers both
            val before = c.previousTarget()
            val after = c.upcoming()
            val list = mutableListOf<MediaItemData>()
            if (before != null) list += itemData(before, false, before.durationMs / 1000.0, "#previous")
            currentIndex = list.size
            list += itemData(cur, true, s.duration)
            if (after != null) list += itemData(after, false, after.durationMs / 1000.0, "#next")
            b.setPlaylist(list)
            b.setCurrentMediaItemIndex(currentIndex)
            b.setContentPositionMs(PositionSupplier { (c.livePosition() * 1000.0).toLong() })
        }
        return b.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) c.play() else c.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        c.pause()
        return Futures.immediateVoidFuture()
    }

    private var currentIndex = 0

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when {
            mediaItemIndex > currentIndex -> c.next()
            mediaItemIndex in 0 until currentIndex -> c.previous()
            // Previous a few seconds into the song: back to its start
            else -> c.seekTo(maxOf(0L, positionMs) / 1000.0)
        }
        return Futures.immediateVoidFuture()
    }
}

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val c = (application as App).player
        val player = EnginePlayer(Looper.getMainLooper(), c)
        c.onChange = { player.refresh() }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady) stopSelf()
    }

    override fun onDestroy() {
        (application as App).player.onChange = null
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
