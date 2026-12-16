package com.aquanode.music.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
        if (savedInstanceState == null) openHandedFile(intent)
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

    // "Open with": a song handed over by another app (a file manager) plays
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openHandedFile(intent)
    }

    private fun openHandedFile(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        if (uri.scheme != "content" && uri.scheme != "file") return
        (application as App).player.playHanded(uri)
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
    val quickMp3 by player.quickMp3.collectAsStateWithLifecycle()

    LaunchReport(app)

    val pager = rememberPagerState(pageCount = { 2 })
    // Back on the effects goes to the files (on the files it closes the app, as before)
    val backScope = rememberCoroutineScope()
    BackHandler(enabled = pager.currentPage == 1) { backScope.launch { pager.animateScrollToPage(0) } }
    val pillSpace = 132
    AppShell(
        pager = pager,
        onToggleLook = onToggleLook,
        files = {
            FilesScreen(
                onPlay = { player.playTrack(it) }, onSort = { player.setSort(it) },
                onFolders = { player.setShownFolders(it) }, tracks = tracks, scanned = scanned, hasPermission = granted,
                onAskPermission = { ask.launch(audioPermission()) },
                current = state.current, isPlaying = state.isPlaying, sort = sort,
                folders = folders, shownFolders = shown, bottomPadding = pillSpace,
                onFlushRecent = { player.flushRecent() },
                onReloadRecent = { player.reloadRecent() },
            )
        },
        effects = {
            EffectsScreen(
                fx = fx, slots = slots, resample = resample, tempo = tempo, lanes = lanes,
                interval = interval, granular = granular, scratch = scratch, songSeconds = state.duration,
                visible = pager.currentPage == 1, bottomPadding = pillSpace,
                focusKnob = { FocusKnob(focus, onFocus, onFocusDone) },
                quickMp3 = quickMp3, onQuickMp3 = { player.setQuickMp3(it) },
                autoTurnOff = autoOff, onAutoTurnOff = { player.setAutoTurnOff(it) },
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
                // Previous / Next held: with Scratch at its Inertia's speed, else in 10-second steps
                onSweepStart = { dir -> val sc = if (ahead) scratch.copy(on = false) else scratch; player.sweepStart(dir, sc.on, sc.inertia) },
                onSweepEnd = { player.sweepEnd() },
            )
        },
    )
}

/** The frame: logo, the two tabs, the pages, the player pill on top. */
@Composable
fun AppShell(
    pager: androidx.compose.foundation.pager.PagerState,
    onToggleLook: () -> Unit,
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
                // Auto Turn Off moved to the Effects page, beside MP3 Quick Jumps (Toggles.kt)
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
 * The colour focus: a little knob of the colour circle on the Effects page. Turn it (up or right) and the
 * whole look goes round the colours; it goes on round endlessly. Tap it twice for the app's own blue.
 */
@Composable
internal fun FocusKnob(focus: Float, onFocus: (Float) -> Unit, onDone: () -> Unit) {
    val p = LocalPalette.current
    val now by androidx.compose.runtime.rememberUpdatedState(focus)
    val set by androidx.compose.runtime.rememberUpdatedState(onFocus)
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    val ring = remember { androidx.compose.ui.graphics.Brush.sweepGradient(FOCUS_RING) }
    androidx.compose.foundation.Canvas(
        Modifier
            .size(48.dp)
            .semantics { contentDescription = "Colour wheel. Drag to adjust, double-tap to reset." }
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
        val r = 15.dp.toPx()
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
