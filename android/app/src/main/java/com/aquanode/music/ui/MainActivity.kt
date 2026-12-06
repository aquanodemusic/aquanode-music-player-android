package com.aquanode.music.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color as AColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.aquanode.music.App
import com.aquanode.music.player.PlaybackService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var controller: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as App
        // connected for as long as the screen exists (not only while it is visible), so the
        // media session stays up when the app is put away or the screen goes off
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controller = MediaController.Builder(this, token).buildAsync()
        val uiPrefs = getSharedPreferences("ui", Context.MODE_PRIVATE)
        setContent {
            var ink by remember { mutableStateOf(uiPrefs.getBoolean("ink", false)) }
            var focus by remember { mutableStateOf(uiPrefs.getFloat("focus", 0f)) }
            LaunchedEffect(ink) {
                val style = if (ink) SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT)
                            else SystemBarStyle.dark(AColor.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            AqTheme(ink, focus) {
                MainScreen(app, onToggleLook = {
                    ink = !ink
                    uiPrefs.edit().putBoolean("ink", ink).apply()
                }, focus = focus, onFocus = { focus = it }, onFocusDone = { uiPrefs.edit().putFloat("focus", focus).apply() })
            }
        }
    }

    override fun onStop() {
        (application as App).fx.save()
        super.onStop()
    }

    override fun onDestroy() {
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onDestroy()
    }
}

private fun audioPermission() =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainScreen(app: App, onToggleLook: () -> Unit, focus: Float = 0f, onFocus: (Float) -> Unit = {}, onFocusDone: () -> Unit = {}) {
    val p = LocalPalette.current
    val player = app.player
    val fx = app.fx
    val ctx = app.applicationContext

    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, audioPermission()) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) player.rescan()
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(audioPermission()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = ContextCompat.checkSelfPermission(ctx, audioPermission()) == PackageManager.PERMISSION_GRANTED
        if (granted) player.rescan()
    }

    val state by player.state.collectAsStateWithLifecycle()
    val tracks by player.visibleTracks.collectAsStateWithLifecycle()
    val scanned by player.scanned.collectAsStateWithLifecycle()
    val sort by player.sort.collectAsStateWithLifecycle()
    val folders by player.folders.collectAsStateWithLifecycle()
    val shown by player.shownFolders.collectAsStateWithLifecycle()
    val slots by fx.slots.collectAsStateWithLifecycle()
    val resample by fx.resample.collectAsStateWithLifecycle()
    val tempo by fx.tempo.collectAsStateWithLifecycle()
    val lanes by fx.lanes.collectAsStateWithLifecycle()
    val interval by fx.interval.collectAsStateWithLifecycle()
    val granular by fx.granular.collectAsStateWithLifecycle()
    val scratch by fx.scratch.collectAsStateWithLifecycle()
    val ahead by fx.lookahead.collectAsStateWithLifecycle()
    val autoOff by player.autoTurnOff.collectAsStateWithLifecycle()

    LaunchReport(app)

    val pager = rememberPagerState(pageCount = { 2 })
    val pillSpace = 132
    AppShell(
        pager = pager,
        onToggleLook = onToggleLook,
        focus = focus, onFocus = onFocus, onFocusDone = onFocusDone,
        autoTurnOff = autoOff,
        onAutoTurnOff = { player.setAutoTurnOff(it) },
        files = {
            FilesScreen(
                onPlay = { player.playTrack(it) }, onSort = { player.setSort(it) },
                onFolders = { player.setShownFolders(it) }, tracks = tracks, scanned = scanned, hasPermission = granted,
                onAskPermission = { ask.launch(audioPermission()) },
                current = state.current, isPlaying = state.isPlaying, sort = sort,
                folders = folders, shownFolders = shown, bottomPadding = pillSpace,
            )
        },
        effects = {
            EffectsScreen(
                fx = fx, slots = slots, resample = resample, tempo = tempo, lanes = lanes,
                interval = interval, granular = granular, scratch = scratch, songSeconds = state.duration,
                visible = pager.currentPage == 1, bottomPadding = pillSpace,
            )
        },
        pill = { mod ->
            MiniPlayer(
                s = state,
                onToggle = { player.togglePlay() },
                onNext = { player.next() },
                onPrevious = { player.previous() },
                onMode = { player.cycleMode() },
                onSeek = { player.seekTo(it) },
                modifier = mod,
                interval = if (ahead) interval.copy(on = false) else interval,
                // (Scratch rests while the Spectrogram shows the notes ahead)
                scratch = if (ahead) scratch.copy(on = false) else scratch,
                onScratchBegin = { player.scratchBegin(it) },
                onScratchMove = { player.scratchMove(it) },
                onScratchEnd = { player.scratchEnd(it) },
            )
        },
    )
}

/** The frame: logo, the two tabs, the pages, the player pill on top. */
@Composable
fun AppShell(
    pager: androidx.compose.foundation.pager.PagerState,
    onToggleLook: () -> Unit,
    focus: Float,
    onFocus: (Float) -> Unit,
    onFocusDone: () -> Unit,
    autoTurnOff: Boolean,
    onAutoTurnOff: (Boolean) -> Unit,
    files: @Composable () -> Unit,
    effects: @Composable () -> Unit,
    pill: @Composable (Modifier) -> Unit,
) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(p.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = 30.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Logo(onClick = onToggleLook)
                Spacer(Modifier.width(14.dp))
                FocusKnob(focus, onFocus, onFocusDone)
            }
            // the tabs, as the phone's own music player has them
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                listOf("Files", "Effects").forEachIndexed { i, label ->
                    val selected = pager.currentPage == i
                    Text(
                        label,
                        color = if (selected) p.text else p.textDim,
                        fontSize = if (selected) 32.sp else 21.sp,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        fontFamily = p.titleFamily, fontStyle = p.titleStyle,
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() }, indication = null,
                        ) { scope.launch { pager.animateScrollToPage(i) } },
                    )
                }
                Spacer(Modifier.weight(1f))
                // Auto Turn Off: on, Android may pause the music (a video, a call); off, it plays on.
                // A tap switches it; a finger held on it for 2 seconds says what it does.
                var info by remember { mutableStateOf(false) }
                val autoNow by androidx.compose.runtime.rememberUpdatedState(autoTurnOff)
                val switchNow by androidx.compose.runtime.rememberUpdatedState(onAutoTurnOff)
                Row(
                    Modifier
                        .align(Alignment.CenterVertically)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                var held = true
                                val up = withTimeoutOrNull(2000L) {
                                    val r = waitForUpOrCancellation()
                                    held = false
                                    r
                                }
                                if (!held) {
                                    if (up != null) { up.consume(); switchNow(!autoNow) }
                                } else {
                                    info = true
                                    // (the rest of the touch is the popup's)
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        ev.changes.forEach { it.consume() }
                                        if (ev.changes.none { it.pressed }) break
                                    }
                                }
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Auto Turn Off", color = if (autoTurnOff) p.text else p.textDim, fontSize = 12.sp, maxLines = 1,
                        fontFamily = p.titleFamily, fontStyle = p.titleStyle,
                    )
                    Switch(
                        autoTurnOff, null,
                        modifier = Modifier.scale(0.72f),
                        colors = SwitchDefaults.colors(checkedTrackColor = p.accent),
                    )
                }
                if (info) androidx.compose.material3.AlertDialog(
                    onDismissRequest = { info = false },
                    title = { Text("Auto Turn Off") },
                    text = {
                        Text("Turning Auto Turn Off off lets Aquanode Music keep playing even when music plays in another app " +
                             "(a video, another player, a call).\n\nTurned on, Aquanode Music stops whenever something else " +
                             "wants to play, as music players usually do - and switching it on while Aquanode Music plays stops it.\n\n" +
                             "Unplugging headphones always stops it.")
                    },
                    confirmButton = { androidx.compose.material3.TextButton({ info = false }) { Text("Close") } },
                )
            }
            Spacer(Modifier.padding(top = 14.dp))
            HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1) { page ->
                if (page == 0) files() else effects()
            }
        }
        pill(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp))
    }
}

/** After the app closed unexpectedly: what Android recorded (to copy), and an unsaved take to save */
@Composable
private fun LaunchReport(app: App) {
    val ctx = app.applicationContext
    var report by remember { mutableStateOf(com.aquanode.music.CrashReport.pending(ctx)) }
    var leftover by remember { mutableStateOf(com.aquanode.music.fx.Recording.hasLeftover()) }
    if (report == null && !leftover) return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { report = null; leftover = false },
        title = { Text(if (report != null) "Aquanode Music closed unexpectedly" else "An unsaved recording") },
        text = {
            Column {
                if (leftover)
                    Text("A recording from last time was not saved yet. It can still be saved as the next outputN.flac.",
                        modifier = Modifier.padding(bottom = 10.dp))
                report?.let { r ->
                    Text("This is what Android noted about it (it stays on this phone; copy it if you want to pass it on):",
                        fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                    Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                        Text(r, fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (leftover)
                    androidx.compose.material3.TextButton({ com.aquanode.music.fx.Recording.saveLeftover(); leftover = false }) { Text("Save the recording") }
                report?.let { r ->
                    androidx.compose.material3.TextButton({
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Aquanode Music report", r))
                    }) { Text("Copy") }
                }
            }
        },
        dismissButton = { androidx.compose.material3.TextButton({ report = null; leftover = false }) { Text("Close") } },
    )
}

/**
 * The colour focus: a little knob of the colour circle beside the logo. Turn it (up or right) and the
 * whole look goes round the colours; it goes on round endlessly. Tap it twice for the app's own blue.
 */
@Composable
private fun FocusKnob(focus: Float, onFocus: (Float) -> Unit, onDone: () -> Unit) {
    val p = LocalPalette.current
    val now by androidx.compose.runtime.rememberUpdatedState(focus)
    val set by androidx.compose.runtime.rememberUpdatedState(onFocus)
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    val ring = remember { androidx.compose.ui.graphics.Brush.sweepGradient(FOCUS_RING) }
    androidx.compose.foundation.Canvas(
        Modifier
            .size(30.dp)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { set(0f); done() })
            }
            .pointerInput(Unit) {
                var v = 0f
                detectDragGestures(
                    onDragStart = { v = now },
                    onDragEnd = { done() },
                    onDragCancel = { done() },
                ) { change, amount ->
                    change.consume()
                    v += (amount.x - amount.y) / (260.dp.toPx())
                    set(((v % 1f) + 1f) % 1f)
                }
            }
    ) {
        val r = size.minDimension / 2f
        val c = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
        // the circle of colours (turned so the app's own blue sits at the top), the knob's face, its mark
        rotate(-90f) { drawCircle(ring, r, c) }
        drawCircle(p.backgroundSolid, r * 0.62f, c)
        val a = Math.toRadians((focus * 360f - 90f).toDouble())
        drawLine(p.accent, c + androidx.compose.ui.geometry.Offset((kotlin.math.cos(a) * r * 0.18f).toFloat(), (kotlin.math.sin(a) * r * 0.18f).toFloat()),
            c + androidx.compose.ui.geometry.Offset((kotlin.math.cos(a) * r * 0.55f).toFloat(), (kotlin.math.sin(a) * r * 0.55f).toFloat()),
            strokeWidth = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}
