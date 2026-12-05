package com.aquanode.music.fx

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import com.aquanode.music.CrashReport
import com.aquanode.music.engine.NativeEngine
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RecordStatus(
    val recording: Boolean = false,
    val saving: Boolean = false,
    val seconds: Double = 0.0,
    val message: String? = null,
)

/**
 * Record (slot 5): the engine writes the take to a FLAC file in the app's cache as it records;
 * when it ends (Stop, or 3:00) the take becomes a new file Music/AquanodeMusic/outputN.flac,
 * N one more than the highest there. Nothing is ever written over: not the songs, not an
 * earlier take.
 */
object Recording {
    const val MAX_SECONDS = 180.0
    private const val FOLDER = "AquanodeMusic"
    private val scope = com.aquanode.music.safeMainScope("recording")
    private var poll: Job? = null
    private lateinit var app: Context
    var onSaved: (() -> Unit)? = null      // the Files list looks again

    private val _status = MutableStateFlow(RecordStatus())
    val status: StateFlow<RecordStatus> = _status

    fun init(context: Context) { app = context.applicationContext }

    private fun takeFile() = File(app.cacheDir, "take.flac")

    /** a take that was recorded but never saved (the app closed while saving) */
    fun hasLeftover(): Boolean = try {
        NativeEngine.recordState() == 0 && takeFile().length() > 4096
    } catch (_: Throwable) { false }

    fun saveLeftover() {
        if (_status.value.saving || _status.value.recording) return
        scope.launch { finish(fromLeftover = true) }
    }

    fun start() {
        if (_status.value.recording || _status.value.saving) return
        CrashReport.crumb("record: start")
        if (!NativeEngine.recordStart(takeFile().absolutePath, MAX_SECONDS)) {
            _status.value = RecordStatus(message = "The recording could not start")
            return
        }
        _status.value = RecordStatus(recording = true)
        watch()
    }

    fun stop() {
        CrashReport.crumb("record: stop pressed at %.1f s".format(_status.value.seconds))
        NativeEngine.recordStop()
    }

    fun stopIfRecording() { if (_status.value.recording) stop() }

    private fun watch() {
        poll?.cancel()
        poll = scope.launch {
            try { watchLoop() } catch (e: Throwable) {
                CrashReport.crumb("record: watch failed: $e")
                _status.value = RecordStatus(message = "Recording stopped: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun watchLoop() {
        run {
            while (true) {
                when (NativeEngine.recordState()) {
                    1, 2 -> _status.value = _status.value.copy(recording = true, seconds = NativeEngine.recordSeconds())
                    3 -> { CrashReport.crumb("record: take finished"); finish(); return }
                    4 -> {
                        CrashReport.crumb("record: nothing recorded")
                        NativeEngine.recordAcknowledge()
                        _status.value = RecordStatus(message = "Nothing was recorded (did the song play?)")
                        return
                    }
                    else -> return
                }
                delay(200)
            }
        }
    }

    private suspend fun finish(fromLeftover: Boolean = false) {
        val secs = if (fromLeftover) 0.0 else NativeEngine.recordSeconds()
        _status.value = RecordStatus(saving = true, seconds = secs)
        val result = withContext(Dispatchers.IO) {
            try { Result.success(saveToMusic(app, takeFile())) } catch (e: Throwable) { Result.failure(e) }
        }
        CrashReport.crumb("record: save ${if (result.isSuccess) "done: " + result.getOrNull() else "failed: " + result.exceptionOrNull()}")
        if (!fromLeftover) NativeEngine.recordAcknowledge()
        _status.value = result.fold(
            onSuccess = { name ->
                takeFile().delete()
                RecordStatus(seconds = secs, message = "Saved as Music/$FOLDER/$name")
            },
            onFailure = { RecordStatus(seconds = secs, message = "Could not save: ${it.message ?: "unknown error"}") },
        )
        if (result.isSuccess) try { onSaved?.invoke() } catch (e: Throwable) { CrashReport.crumb("record: rescan failed: $e") }
    }

    // ---- into the Music folder, through Android's media store ---------------------------------------
    private val relPath = Environment.DIRECTORY_MUSIC + "/" + FOLDER + "/"
    private val outputName = Regex("""^output(\d+)\.flac$""", RegexOption.IGNORE_CASE)

    /** one more than the highest outputN.flac in the folder (pending and trashed ones counted too) */
    private fun nextNumber(context: Context): Int {
        var highest = 0
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        val args = arrayOf(relPath)
        val cursor = if (Build.VERSION.SDK_INT >= 30) {
            val q = Bundle().apply {
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
            }
            context.contentResolver.query(collection, projection, q, null)
        } else context.contentResolver.query(collection, projection, selection, args, null)
        cursor?.use { c ->
            while (c.moveToNext())
                outputName.find(c.getString(0) ?: "")?.let { highest = maxOf(highest, it.groupValues[1].toIntOrNull() ?: 0) }
        }
        // and what lies in the folder itself (a file the media index has not seen yet)
        try {
            @Suppress("DEPRECATION")
            File(Environment.getExternalStorageDirectory(), relPath).list()?.forEach { n ->
                outputName.find(n)?.let { highest = maxOf(highest, it.groupValues[1].toIntOrNull() ?: 0) }
            }
        } catch (_: Exception) {}
        return highest + 1
    }

    /** a new file, written while pending (hidden), published once complete; returns its name */
    private fun saveToMusic(context: Context, src: File): String {
        require(src.exists() && src.length() > 0) { "the take is empty" }
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        CrashReport.crumb("save: take ${src.length()} bytes")
        val name = "output${nextNumber(context)}.flac"
        CrashReport.crumb("save: as $name")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/flac")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("the media store would not make the file")
        CrashReport.crumb("save: made $uri")
        try {
            val out = resolver.openOutputStream(uri, "w") ?: error("the file could not be opened for writing")
            out.use { o -> src.inputStream().use { it.copyTo(o, 1 shl 16) }; o.flush() }
            CrashReport.crumb("save: written")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            CrashReport.crumb("save: published")
        } catch (e: Exception) {
            try { resolver.delete(uri, null, null) } catch (_: Exception) {}
            throw e
        }
        // the name it really got (the store renames on a clash it finds)
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: name
        }
        return name
    }
}
