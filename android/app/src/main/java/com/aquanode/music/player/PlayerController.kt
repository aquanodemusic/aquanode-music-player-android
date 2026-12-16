package com.aquanode.music.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.aquanode.music.engine.NativeEngine
import com.aquanode.music.library.Covers
import com.aquanode.music.library.Library
import com.aquanode.music.library.PlayCounts
import com.aquanode.music.library.Track
import java.text.Collator
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// short: the files header's name for it (the menu shows label)
enum class SortMode(val label: String, val short: String = label) {
    NAME("Name"), DATE("Date"), PLAYED("Most played"), RECENT("Previously played", "Previous")
}

enum class PlayMode(val label: String) { REPEAT_ONE("Repeat this song"), NEXT("Play the next one"), RANDOM("Play a random one") }

data class PlayerState(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val loading: Boolean = false,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val mode: PlayMode = PlayMode.REPEAT_ONE,
)

/**
 * The app's one player: what plays, the list it plays from, the play mode,
 * audio focus. The screen and the media session (lock screen, notification,
 * headphone buttons) both work through it.
 */
class PlayerController(private val app: Context) {
    private val scope = com.aquanode.music.safeMainScope("player")
    private val prefs = app.getSharedPreferences("player", Context.MODE_PRIVATE)
    val counts = PlayCounts(app)

    // ---- the library ------------------------------------------------------------
    private val _allTracks = MutableStateFlow<List<Track>>(emptyList())
    val allTracks: StateFlow<List<Track>> = _allTracks
    private val _scanned = MutableStateFlow(false)
    val scanned: StateFlow<Boolean> = _scanned

    val sort = MutableStateFlow(runCatching { SortMode.valueOf(prefs.getString("sort", "NAME")!!) }.getOrDefault(SortMode.NAME))
    /** the folders shown; empty = every folder */
    val shownFolders = MutableStateFlow(prefs.getStringSet("folders", emptySet())!!.toSet())

    val folders: StateFlow<List<String>> = _allTracks
        .map { list -> list.map { it.folder }.distinct().sortedWith(compareBy(Collator.getInstance()) { it }) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    // "Previously played": the order as it was when the list was last opened, flushed or rescanned, so a
    // song played from it does not jump to the top under the finger (and Next goes on down the list)
    private val recentShown = MutableStateFlow(counts.recent())

    val visibleTracks: StateFlow<List<Track>> =
        combine(_allTracks, sort, shownFolders, counts.version, recentShown) { all, s, shown, _, recent -> arrange(all, s, shown, recent) }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private fun arrange(all: List<Track>, s: SortMode, shown: Set<String>, recent: List<String>): List<Track> {
        val list = if (shown.isEmpty()) all else all.filter { it.folder in shown }
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        val byName = compareBy<Track, String>(collator) { it.name }
        return when (s) {
            SortMode.NAME -> list.sortedWith(byName)
            SortMode.DATE -> list.sortedWith(compareByDescending<Track> { it.dateModified }.then(byName))
            SortMode.PLAYED -> {
                val c = list.associate { it.path to counts.count(it.path) }
                list.sortedWith(compareByDescending<Track> { c[it.path] ?: 0 }.then(byName))
            }
            // the songs played last, newest first (up to 100; songs no longer on the phone drop out)
            SortMode.RECENT -> {
                val byPath = list.associateBy { it.path }
                recent.mapNotNull { byPath[it] }
            }
        }
    }

    fun setSort(s: SortMode) {
        if (s == SortMode.RECENT) recentShown.value = counts.recent()
        sort.value = s
        prefs.edit().putString("sort", s.name).apply()
    }

    /** "Previously played" in the order as it is now (its reload button) */
    fun reloadRecent() {
        recentShown.value = counts.recent()
    }

    /** forgets the "Previously played" list (only the list: no song is touched) */
    fun flushRecent() {
        counts.flushRecent()
        recentShown.value = emptyList()
    }

    fun setShownFolders(f: Set<String>) {
        shownFolders.value = f
        prefs.edit().putStringSet("folders", f).apply()
    }

    fun rescan() {
        com.aquanode.music.CrashReport.crumb("library: rescan")
        scope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { Library.scan(app) }.getOrDefault(emptyList()) }
            recentShown.value = counts.recent()
            _allTracks.value = list
            _scanned.value = true
            // folders that are gone stay out of the filter
            val present = list.map { it.folder }.toSet()
            if (shownFolders.value.any { it !in present }) setShownFolders(shownFolders.value.filter { it in present }.toSet())
        }
    }

    // ---- playback ------------------------------------------------------------------
    private val _state = MutableStateFlow(
        PlayerState(mode = runCatching { PlayMode.valueOf(prefs.getString("mode", "REPEAT_ONE")!!) }.getOrDefault(PlayMode.REPEAT_ONE))
    )
    val state: StateFlow<PlayerState> = _state

    /** the media session's player listens here */
    var onChange: (() -> Unit)? = null
    var artwork: ByteArray? = null
        private set

    private var pollJob: Job? = null
    private var stopStreamJob: Job? = null
    private var lastLoops = 0
    private var lastEnds = 0
    private var fd: ParcelFileDescriptor? = null
    private var triedFd = false
    private var loadedGen = 0
    private val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var pausedByFocusLoss = false
    private var ended = false

    init {
        NativeEngine.create()
        NativeEngine.setLoop(_state.value.mode == PlayMode.REPEAT_ONE)
        lastLoops = NativeEngine.loopCount()
        lastEnds = NativeEngine.endCount()
    }

    /** the songs played before this one, newest last (for Previous) */
    private val history = ArrayDeque<Track>()

    /** Play the supplied file. Different folders and providers can contain tracks with identical names. */
    fun playHanded(uri: Uri) {
        val all = _allTracks.value
        val mediaId = if (uri.authority == MediaStore.AUTHORITY && uri.pathSegments.firstOrNull() != "internal")
            uri.lastPathSegment?.toLongOrNull() else null
        val known = all.firstOrNull { it.uri == uri }
            ?: mediaId?.let { id -> all.firstOrNull { it.id == id } }
            ?: if (uri.scheme == "file") all.firstOrNull { it.path == uri.path } else null
        if (known != null) {
            playTrack(known)
            return
        }
        var name: String? = null
        try {
            app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0)
            }
        } catch (_: Exception) {}
        if (name == null) name = uri.lastPathSegment?.substringAfterLast('/')
        val file = name ?: "Song"
        val ext = file.substringAfterLast('.', "").lowercase()
        playTrack(Track(id = -1L, path = uri.toString(), name = file.substringBeforeLast('.'), ext = ext, folder = "",
                        dateModified = 0L, durationMs = 0L, uri = uri))
    }

    fun playTrack(t: Track, fromHistory: Boolean = false) {
        sweepEnd()  // A held button must never seek through a newly selected track.
        val before = _state.value.current
        if (!fromHistory && before != null && before.path != t.path) {
            history.addLast(before)
            while (history.size > 300) history.removeFirst()
        }
        ensureService()
        com.aquanode.music.CrashReport.crumb("play: ${t.name}.${t.ext}")
        stopStreamJob?.cancel()
        closeFd()
        triedFd = false
        ended = false
        artwork = null
        counts.increment(t.path)
        if (t.id >= 0) {   // (a song of the library; not one handed over from elsewhere)
            counts.touchRecent(t.path)
            // an empty "Previously played" shows the first song at once (nothing can jump under the finger yet)
            if (recentShown.value.isEmpty()) recentShown.value = counts.recent()
        }
        NativeEngine.setQuickMp3(quickMp3.value)   // (Effects > MP3 Quick Jumps)
        NativeEngine.load(t.path, true)
        if (!NativeEngine.startStream())
            Toast.makeText(app, "The audio output could not be opened", Toast.LENGTH_SHORT).show()
        requestFocus()
        _state.value = _state.value.copy(current = t, loading = true, position = 0.0, duration = t.durationMs / 1000.0, isPlaying = true)
        onChange?.invoke()
        startPolling()
        scope.launch {
            artwork = Covers.artworkBytes(app, t)
            if (_state.value.current == t) onChange?.invoke()
        }
    }

    fun play() {
        val s = _state.value
        val cur = s.current
        if (cur == null) {
            visibleTracks.value.firstOrNull()?.let { playTrack(it) }
            return
        }
        if (ended || NativeEngine.loadState() != 2) { playTrack(cur, fromHistory = true); return }
        ensureService()
        stopStreamJob?.cancel()
        NativeEngine.startStream()
        requestFocus()
        NativeEngine.play()
        _state.value = s.copy(isPlaying = true)
        onChange?.invoke()
        startPolling()
    }

    fun pause() {
        NativeEngine.pause()
        _state.value = _state.value.copy(isPlaying = false)
        onChange?.invoke()
        scheduleStreamStop()
    }

    fun togglePlay() = if (_state.value.isPlaying) pause() else play()

    // ---- Scratch: the finger on the playhead -------------------------------------------------
    private var scratching = false

    fun scratchBegin(seconds: Double) {
        val s = _state.value
        if (s.current == null || s.loading) return
        scratching = true
        NativeEngine.scratchBegin(seconds)
        _state.value = s.copy(position = seconds)
    }

    fun scratchMove(seconds: Double) {
        if (scratching) NativeEngine.scratchMove(seconds)
    }

    /** let go: the scrub ends, and the song plays on (or stays paused) from where it is heard */
    fun scratchEnd(@Suppress("UNUSED_PARAMETER") seconds: Double = 0.0) {
        if (!scratching && !NativeEngine.isScratching()) return
        scratching = false
        NativeEngine.scratchEnd()
        _state.value = _state.value.copy(position = NativeEngine.position())
        onChange?.invoke()
    }

    // ---- Previous / Next held: the song swept through ---------------------------------------
    // With Scratch on (Fine too): the song glides on (or back) at the Inertia's top speed - 2x with Inertia off -
    // heard as it goes, like a hand on it. With Scratch off: 10-second steps, each heard for a moment. Let go: it
    // plays on from there (or stays paused).
    private var sweepJob: Job? = null
    private var sweepPausedBefore = false

    fun sweepStart(direction: Int, scratchOn: Boolean, inertia: Float) {
        val s = _state.value
        if (s.current == null || s.loading || sweepJob != null || NativeEngine.loadState() != 2) return
        val dur = s.duration
        if (dur <= 0.0) return
        if (scratchOn) {
            stopStreamJob?.cancel()
            NativeEngine.startStream()
            val speed = if (inertia > 0f) com.aquanode.music.fx.inertiaTopSpeed(inertia).toDouble() else 2.0
            var target = livePosition().coerceIn(0.0, dur)
            scratching = true
            NativeEngine.scratchBegin(target)
            sweepJob = scope.launch {
                var last = System.nanoTime()
                while (isActive) {
                    delay(16)
                    val now = System.nanoTime()
                    target = (target + direction * speed * (now - last) / 1.0e9).coerceIn(0.0, dur)
                    last = now
                    NativeEngine.scratchMove(target)
                }
            }
        } else {
            sweepPausedBefore = !s.isPlaying
            if (sweepPausedBefore) play()   // (heard while held; paused again on letting go)
            sweepJob = scope.launch {
                var pos = livePosition()
                while (isActive) {
                    pos = (pos + 10.0 * direction).coerceIn(0.0, maxOf(0.0, dur - 1.0))
                    seekTo(pos)
                    delay(350)   // the moment heard at each step
                    pos = livePosition()
                }
            }
        }
    }

    fun sweepEnd() {
        val job = sweepJob ?: return
        job.cancel()
        sweepJob = null
        if (scratching) {
            scratchEnd()
            if (!_state.value.isPlaying) scheduleStreamStop()
        } else if (sweepPausedBefore) {
            sweepPausedBefore = false
            pause()
        }
    }

    fun seekTo(seconds: Double) {
        NativeEngine.seek(seconds)
        _state.value = _state.value.copy(position = seconds)
        onChange?.invoke()
    }

    /** the Next button: the next in the list, or a random one in Random mode */
    fun next() {
        upcoming()?.let { playTrack(it) }
    }

    private var randomPick: Track? = null
    private var randomPickFor: String? = null

    /** the song Next goes to (the lock screen shows it as the next item) */
    fun upcoming(): Track? {
        val list = visibleTracks.value
        if (list.isEmpty()) return null
        val cur = _state.value.current
        return if (_state.value.mode == PlayMode.RANDOM) {
            val pick = randomPick
            if (pick != null && randomPickFor == cur?.path && list.any { it.path == pick.path }) pick
            else randomOther(list, cur).also { randomPick = it; randomPickFor = cur?.path }
        } else {
            val i = list.indexOfFirst { it.path == cur?.path }
            list[(i + 1).mod(list.size)]
        }
    }

    /** Previous: back to the start of this song when it has played a few seconds, else the song before */
    fun previous() {
        if (_state.value.current != null && livePosition() > 3.0) {
            seekTo(0.0)
            if (!_state.value.isPlaying) play()
            return
        }
        val t = if (history.isNotEmpty()) history.removeLast() else listPrevious() ?: return
        playTrack(t, fromHistory = true)
    }

    /** the song Previous goes to (the lock screen shows it as the item before) */
    fun previousTarget(): Track? = history.lastOrNull() ?: listPrevious()

    private fun listPrevious(): Track? {
        val list = visibleTracks.value
        if (list.isEmpty()) return null
        val i = list.indexOfFirst { it.path == _state.value.current?.path }
        return if (i < 0) list.last() else list[(i - 1).mod(list.size)]
    }

    /**
     * The playback service, started (not only bound) while there is something to play, so the
     * media session and its lock-screen controls do not go away with the screen.
     */
    private fun ensureService() {
        try {
            app.startService(Intent(app, PlaybackService::class.java))
        } catch (_: Exception) {
            // (in the background Android may refuse; the session is still bound then)
        }
    }

    fun livePosition(): Double = if (_state.value.loading) 0.0 else NativeEngine.position()

    private fun randomOther(list: List<Track>, cur: Track?): Track {
        if (list.size == 1) return list[0]
        while (true) {
            val t = list[Random.nextInt(list.size)]
            if (t.path != cur?.path) return t
        }
    }

    fun setMode(m: PlayMode) {
        NativeEngine.setLoop(m == PlayMode.REPEAT_ONE)
        _state.value = _state.value.copy(mode = m)
        prefs.edit().putString("mode", m.name).apply()
        onChange?.invoke()
    }

    fun cycleMode() = setMode(PlayMode.entries[(_state.value.mode.ordinal + 1) % PlayMode.entries.size])

    private fun onEnded() {
        when (_state.value.mode) {
            PlayMode.REPEAT_ONE -> _state.value.current?.let { playTrack(it, fromHistory = true) }   // (repeat switched on at the very end)
            PlayMode.NEXT, PlayMode.RANDOM -> next()
        }
    }

    // ---- the poll: position, the end of a song, restarts ------------------------------
    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            var idle = 0
            while (isActive) {
                tick()
                val s = _state.value
                idle = if (s.isPlaying || s.loading) 0 else idle + 1
                if (idle > 10) break
                delay(200)
            }
        }
    }

    private fun tick() {
        val s = _state.value
        val loads = NativeEngine.loadState()
        var loading = s.loading
        if (loading && loads == 2) {
            loading = false
            loadedGen = NativeEngine.loadGeneration()
            onChange?.invoke()
        }
        if (loading && loads == 3) {
            val cur = s.current
            if (cur != null && !triedFd) {
                // the path could not be read directly: through the media index instead
                triedFd = true
                try {
                    fd = app.contentResolver.openFileDescriptor(cur.uri, "r")
                    fd?.let { NativeEngine.load("/proc/self/fd/${it.fd}", true); return }
                } catch (_: Exception) {}
            }
            Toast.makeText(app, "This file could not be opened", Toast.LENGTH_SHORT).show()
            _state.value = s.copy(loading = false, isPlaying = false)
            onChange?.invoke()
            return
        }

        // a song that ended goes straight on to the next, without telling the session it paused
        // in between (from the background Android may not let the playback come back to the front)
        val ends = NativeEngine.endCount()
        if (ends != lastEnds) {
            lastEnds = ends
            ended = true
            if (s.current != null) { onEnded(); return }
        }

        val loops = NativeEngine.loopCount()
        if (loops != lastLoops) {
            s.current?.let { t ->
                repeat(loops - lastLoops) { counts.increment(t.path) }
                if (t.id >= 0) counts.touchRecent(t.path)   // (a song beginning again is played again)
            }
            lastLoops = loops
        }
        val playingNow = NativeEngine.isPlaying()
        _state.value = s.copy(
            loading = loading,
            isPlaying = if (loading) s.isPlaying else playingNow,
            position = NativeEngine.position(),
            duration = NativeEngine.duration().takeIf { it > 0 } ?: s.duration,
        )
        if (!loading && s.isPlaying != playingNow) onChange?.invoke()

        if (!loading && !playingNow && sweepJob == null) scheduleStreamStop()
    }

    private fun scheduleStreamStop() {
        if (stopStreamJob?.isActive == true) return
        stopStreamJob = scope.launch {
            delay(4000)
            if (!NativeEngine.isPlaying()) NativeEngine.stopStream()
        }
    }

    private fun closeFd() {
        try { fd?.close() } catch (_: Exception) {}
        fd = null
    }

    // ---- audio focus, and headphones pulled out ---------------------------------------
    /**
     * Auto Turn Off (on by default): the player gives way when Android asks it to (a video, another
     * app's sound, a call). Off: it holds no audio focus at all, so nothing else can stop it - it plays
     * on alongside whatever starts (only the user, the media controls or unplugged headphones pause it).
     * Switching it on again while it plays pauses it.
     */
    val autoTurnOff = MutableStateFlow(prefs.getBoolean("autoTurnOff", true))

    /** MP3 Quick Jumps: MP3s opened with the app's own reader (quick jumps); off, JUCE's (from the next song) */
    val quickMp3 = MutableStateFlow(prefs.getBoolean("quickMp3", true))

    fun setQuickMp3(on: Boolean) {
        quickMp3.value = on
        prefs.edit().putBoolean("quickMp3", on).apply()
        NativeEngine.setQuickMp3(on)
    }

    fun setAutoTurnOff(on: Boolean) {
        autoTurnOff.value = on
        prefs.edit().putBoolean("autoTurnOff", on).apply()
        com.aquanode.music.CrashReport.crumb("auto turn off: $on")
        pausedByFocusLoss = false
        // switched back on: Aquanode Music gives way at once (it stops; whatever else plays goes on, as
        // it takes no audio focus here - it asks for it again when it is played)
        if (on) { if (_state.value.isPlaying) pause() }
        else audioManager.abandonAudioFocusRequest(focusRequest)
    }

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .setOnAudioFocusChangeListener { change ->
            if (!autoTurnOff.value) { pausedByFocusLoss = false; return@setOnAudioFocusChangeListener }
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> { pausedByFocusLoss = false; if (_state.value.isPlaying) pause() }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (_state.value.isPlaying) { pausedByFocusLoss = true; pause() }
                AudioManager.AUDIOFOCUS_GAIN -> if (pausedByFocusLoss) { pausedByFocusLoss = false; play() }
            }
        }
        .build()

    private var noisyRegistered = false
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _state.value.isPlaying) pause()
        }
    }

    private fun requestFocus() {
        if (autoTurnOff.value) audioManager.requestAudioFocus(focusRequest)
        if (!noisyRegistered) {
            ContextCompat.registerReceiver(app, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            noisyRegistered = true
        }
    }
}
