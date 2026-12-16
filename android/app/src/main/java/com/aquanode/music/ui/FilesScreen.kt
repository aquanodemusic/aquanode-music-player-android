package com.aquanode.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.aquanode.music.engine.NativeEngine
import kotlinx.coroutines.isActive
import kotlin.math.max
import kotlin.math.min
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aquanode.music.library.Covers
import com.aquanode.music.library.Library
import com.aquanode.music.library.Track
import com.aquanode.music.player.SortMode
import kotlinx.coroutines.launch

@Composable
fun FilesScreen(
    onPlay: (Track) -> Unit,
    onSort: (SortMode) -> Unit,
    onFolders: (Set<String>) -> Unit,
    tracks: List<Track>,
    scanned: Boolean,
    hasPermission: Boolean,
    onAskPermission: () -> Unit,
    current: Track?,
    isPlaying: Boolean,
    sort: SortMode,
    folders: List<String>,
    shownFolders: Set<String>,
    bottomPadding: Int,
    onFlushRecent: () -> Unit = {},
    onReloadRecent: () -> Unit = {},
) {
    val p = LocalPalette.current
    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
            .background(p.card)
    ) {
        // ---- header: sort, folders, count -------------------------------------------
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 18.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SortSelector(sort, onSort)
            Spacer(Modifier.width(6.dp))
            FolderSelector(folders, shownFolders, onFolders)
            Spacer(Modifier.weight(1f))
            if (sort == SortMode.RECENT) {
                // the list in its order as it is now; Flush forgets the list (never a song itself)
                IconButton(onClick = onReloadRecent, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Refresh, "Reload the list", tint = p.textDim, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(2.dp))
                // (a pill with narrow margins, so the word always fits beside the folders)
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, p.cardLine, RoundedCornerShape(50))
                        .clickable(onClick = onFlushRecent)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Flush", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                }
            }
            else
                Text(
                    "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
                    color = p.textDim, fontSize = 13.sp,
                )
        }

        when {
            !hasPermission -> Message(
                "Aquanode Music needs to see the music files on this phone.",
                "Allow access", onAskPermission,
            )
            !scanned -> Message("Looking for music…", null, null)
            tracks.isEmpty() -> Message(
                if (sort == SortMode.RECENT) "No songs played yet."
                else if (shownFolders.isEmpty()) "No .mp3, .flac or .wav files were found on this phone."
                else "No songs in the chosen folders.", null, null,
            )
            else -> TrackList(onPlay, tracks, current, isPlaying, sort, bottomPadding)
        }
    }
}

@Composable
private fun Message(text: String, button: String?, onClick: (() -> Unit)?) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = p.textDim, fontSize = 15.sp, fontFamily = p.titleFamily, fontStyle = p.titleStyle)
        if (button != null && onClick != null) {
            VSpace(16)
            PillButton(button, onClick, active = true)
        }
    }
}

@Composable
private fun SortSelector(sort: SortMode, onSort: (SortMode) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable { open = true }.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Filled.Sort, "Sort", tint = p.textDim, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(sort.short, color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                fontFamily = p.titleFamily, fontStyle = p.titleStyle)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            SortMode.entries.forEach { m ->
                DropdownMenuItem(
                    text = { Text(m.label) },
                    onClick = { open = false; onSort(m) },
                    trailingIcon = { if (m == sort) Icon(Icons.Default.Check, null) },
                )
            }
        }
    }
}

@Composable
private fun FolderSelector(folders: List<String>, shown: Set<String>, onChange: (Set<String>) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .border(1.dp, p.cardLine, RoundedCornerShape(50))
                .clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Folder, null, tint = p.textDim, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                when (shown.size) {
                    0 -> "All folders"
                    1 -> Library.folderLabel(shown.first()).substringAfterLast(" / ")
                    else -> "${shown.size} folders"
                },
                color = p.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(IntrinsicWidthFor(shown)),
            )
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("All folders", fontWeight = FontWeight.SemiBold) },
                onClick = { onChange(emptySet()) },
                leadingIcon = { Icon(if (shown.isEmpty()) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, null) },
            )
            HorizontalDivider()
            folders.forEach { f ->
                val on = f in shown
                DropdownMenuItem(
                    text = { Text(Library.folderLabel(f), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    onClick = { onChange(if (on) shown - f else shown + f) },
                    leadingIcon = { Icon(if (on) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank, null) },
                )
            }
        }
    }
}

private fun IntrinsicWidthFor(shown: Set<String>) = if (shown.size == 1) 120.dp else 84.dp

@Composable
private fun TrackList(
    onPlay: (Track) -> Unit,
    tracks: List<Track>,
    current: Track?,
    isPlaying: Boolean,
    sort: SortMode,
    bottomPadding: Int,
) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // the list starts at the top whenever its order changes
    LaunchedEffect(sort) { state.scrollToItem(0) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(bottom = bottomPadding.dp + 12.dp, end = if (sort == SortMode.NAME) 22.dp else 0.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(tracks, key = { it.id }) { t ->
                TrackRow(t, t.path == current?.path, isPlaying) { onPlay(t) }
            }
        }
        if (sort == SortMode.NAME && tracks.size > 20) {
            // where each letter starts in the list (a letter without songs goes to the next one that has some)
            val firstIndex = remember(tracks) {
                val m = HashMap<Char, Int>()
                tracks.forEachIndexed { i, t -> m.putIfAbsent(firstLetter(t.name), i) }
                m
            }
            var bubble by remember { mutableStateOf<Char?>(null) }
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 4.dp, bottom = bottomPadding.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AlphabetBar(
                    Modifier,
                    onLetter = { letter ->
                        bubble = letter
                        val i = firstIndex[letter]
                            ?: ALPHABET.dropWhile { it != letter }.firstNotNullOfOrNull { firstIndex[it] }
                            ?: (tracks.size - 1)
                        scope.launch { state.scrollToItem(i) }
                    },
                    onRelease = { bubble = null },
                )
                Spacer(Modifier.height(6.dp))
                BackToTop(state)
            }
            bubble?.let { b ->
                val p = LocalPalette.current
                Box(
                    Modifier.align(Alignment.Center).size(84.dp).clip(RoundedCornerShape(24.dp)).background(p.accent.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center,
                ) { Text(b.toString(), color = p.backgroundSolid, fontSize = 44.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

private val ALPHABET = listOf('#') + ('A'..'Z').toList()

/**
 * Below the alphabet: a little round arrow back to the top of the list, in one quick sweep. It fades out
 * as the list nears its top (over the first few songs) and is gone, and does nothing, at the very top.
 */
@Composable
private fun BackToTop(state: androidx.compose.foundation.lazy.LazyListState) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val fadeOver = with(density) { 360.dp.toPx() }
    val shown by remember {
        derivedStateOf {
            // how far from the top (the rows are about 70 dp each), faded in over the first ~360 dp
            val px = state.firstVisibleItemIndex * with(density) { 70.dp.toPx() } + state.firstVisibleItemScrollOffset
            (px / fadeOver).coerceIn(0f, 1f)
        }
    }
    val alpha by androidx.compose.animation.core.animateFloatAsState(shown, label = "toTop")
    Box(
        Modifier
            .size(22.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .background(p.accent)
            .then(
                if (shown > 0.05f) Modifier.clickable {
                    scope.launch {
                        // far down: most of the way at once, then a short glide to the top
                        if (state.firstVisibleItemIndex > 12) state.scrollToItem(12)
                        state.animateScrollToItem(0)
                    }
                } else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.ArrowUpward, "Back to the top", tint = p.backgroundSolid, modifier = Modifier.size(15.dp))
    }
}

/** the letter a song files under: its first letter or digit, without accents ("(val)Liam" -> V, "Ödland" -> O) */
private fun firstLetter(name: String): Char {
    val c = name.trimStart { !it.isLetterOrDigit() }.firstOrNull() ?: return '#'
    val base = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).first().uppercaseChar()
    return if (base in 'A'..'Z') base else '#'
}

@Composable
private fun AlphabetBar(modifier: Modifier, onLetter: (Char) -> Unit, onRelease: () -> Unit) {
    val p = LocalPalette.current
    var h by remember { mutableStateOf(1) }
    val pickNow by rememberUpdatedState(onLetter)
    val releaseNow by rememberUpdatedState(onRelease)
    Column(
        modifier
            .width(22.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(p.placeholder.copy(alpha = 0.6f))
            .onSizeChanged { h = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) {
                // a finger down on the bar, then sliding: every letter passed is gone to
                awaitEachGesture {
                    var last: Char? = null
                    fun pick(y: Float) {
                        val c = ALPHABET[((y / h) * ALPHABET.size).toInt().coerceIn(0, ALPHABET.size - 1)]
                        if (c != last) { last = c; pickNow(c) }
                    }
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pick(down.position.y)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume()
                        pick(c.position.y)
                    }
                    releaseNow()
                }
            }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ALPHABET.forEach { Text(it.toString(), color = p.textDim, fontSize = 10.sp, lineHeight = 12.5.sp) }
    }
}

@Composable
private fun TrackRow(t: Track, isCurrent: Boolean, isPlaying: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(t, 54)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.name, color = if (isCurrent) p.accent else p.text, fontSize = 16.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                "${formatTime(t.durationMs / 1000.0)} · ${t.ext}", color = p.textDim, fontSize = 13.sp, maxLines = 1,
            )
        }
        if (isCurrent) {
            Spacer(Modifier.width(8.dp))
            PlayingBars(isPlaying)
        }
    }
}

/** the song's own cover, or an empty tile */
@Composable
fun Cover(t: Track?, sizeDp: Int, corner: Int = 12) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val bmp by produceState<ImageBitmap?>(initialValue = t?.let { Covers.cached(it)?.asImageBitmap() }, t) {
        value = t?.let { Covers.listCover(context, it)?.asImageBitmap() }
    }
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape(corner.dp)).background(p.placeholder)
    ) {
        bmp?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

/** whether the playing song shows its level bars (tap them away, tap the empty spot to bring them back) */
object LevelBars {
    private var prefs: android.content.SharedPreferences? = null
    var on by mutableStateOf(true)
        private set

    fun init(context: android.content.Context) {
        prefs = context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).also { on = it.getBoolean("levelBars", true) }
    }

    fun toggle() {
        on = !on
        prefs?.edit()?.putBoolean("levelBars", on)?.apply()
    }

    // How many bars are showing. When the song changes, the new song's row may show its bars before the
    // old row has let go of its own (each row is composed apart): counted, the old row going away can't
    // switch the engine's copy off under the new one.
    private var users = 0

    fun acquire() { if (users++ == 0) NativeEngine.setMeter(true) }
    fun release() { if (users > 0 && --users == 0) NativeEngine.setMeter(false) }
}

// (each band's usual level in music differs: the highs a little lifted so the four bars move alike)
private val BAND_LIFT = floatArrayOf(0f, 1f, 3f, 6f)

/**
 * Four bars: what is heard, in four bands (lows, low mids, high mids, highs), from the engine's output.
 * Only while they are on does the engine keep a copy of its output and work the bands out.
 */
@Composable
private fun PlayingBars(playing: Boolean) {
    val p = LocalPalette.current
    val on = LevelBars.on
    val levels = remember { mutableStateListOf(0f, 0f, 0f, 0f) }
    if (on) {
        DisposableEffect(Unit) {
            LevelBars.acquire()
            onDispose { LevelBars.release() }
        }
        LaunchedEffect(playing) {
            val raw = FloatArray(4)
            var last = 0L
            while (isActive) {
                val t = withFrameNanos { it }
                val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.1f)
                last = t
                val got = playing && runCatching { NativeEngine.meterBands(raw) }.getOrDefault(false)
                if (playing && !got) {
                    // (shown and playing, yet the engine isn't keeping its copy: it is told again)
                    runCatching { NativeEngine.setMeter(true) }
                }
                for (b in 0 until 4) {
                    val target = if (got) ((raw[b] + BAND_LIFT[b] + 50f) / 44f).coerceIn(0f, 1f) else 0f
                    val cur = levels[b]
                    // up quickly, down slowly (as a level meter falls back)
                    levels[b] = if (target > cur) cur + (target - cur) * min(1f, dt * 30f) else max(target, cur - dt * 1.6f)
                }
                if (!playing && levels.all { it < 0.001f }) break
            }
        }
    }
    Box(
        Modifier
            .size(width = 26.dp, height = 26.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { LevelBars.toggle() },
        contentAlignment = Alignment.Center,
    ) {
        if (on) Canvas(Modifier.size(width = 18.dp, height = 16.dp)) {
            val w = size.width / 7f
            for (i in 0 until 4) {
                val f = 0.12f + 0.88f * levels[i]
                val x = w * (0.5f + i * 2f)
                drawLine(p.accent, Offset(x, size.height), Offset(x, size.height * (1f - f)), strokeWidth = w, cap = StrokeCap.Round)
            }
        }
    }
}
