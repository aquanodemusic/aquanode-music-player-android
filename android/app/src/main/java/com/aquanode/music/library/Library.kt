package com.aquanode.music.library

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File

data class Track(
    val id: Long,
    val path: String,
    val name: String,          // the file's name without its extension
    val ext: String,           // "mp3", "flac", "wav"
    val folder: String,        // the folder it is in, as a path relative to the storage root ("Music/Albums/")
    val dateModified: Long,    // seconds: the file's own date
    val durationMs: Long,
    val uri: Uri,
)

/**
 * Every .mp3, .flac and .wav on the phone's own storage, from Android's local
 * media index: nothing online, nothing in hidden folders (and nothing in
 * Android/, where apps keep their private files).
 */
object Library {
    private val extensions = setOf("mp3", "flac", "wav")

    fun scan(context: Context): List<Track> {
        val out = ArrayList<Track>()
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DURATION,
        )
        context.contentResolver.query(collection, projection, null, null, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iData = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iRel = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val iDate = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (c.moveToNext()) {
                val path = c.getString(iData) ?: continue
                val display = c.getString(iName) ?: File(path).name
                val ext = display.substringAfterLast('.', "").lowercase()
                if (ext !in extensions) continue
                val rel = c.getString(iRel) ?: relativeFolderOf(path)
                if (isHidden(path) || rel.startsWith("Android/", ignoreCase = true)) continue
                val id = c.getLong(iId)
                var date = c.getLong(iDate)
                if (date <= 0L) date = File(path).lastModified() / 1000L
                out += Track(
                    id = id,
                    path = path,
                    name = display.substringBeforeLast('.'),
                    ext = ext,
                    folder = rel,
                    dateModified = date,
                    durationMs = c.getLong(iDur),
                    uri = ContentUris.withAppendedId(collection, id),
                )
            }
        }
        // (one entry per file, whatever the index holds twice)
        return out.distinctBy { it.path }
    }

    private fun isHidden(path: String): Boolean =
        path.split('/').dropLast(1).any { it.startsWith('.') } || File(path).name.startsWith('.')

    private fun relativeFolderOf(path: String): String {
        val parent = File(path).parent ?: return ""
        val root = "/storage/emulated/0/"
        return if (parent.startsWith(root)) parent.removePrefix(root) + "/" else "$parent/"
    }

    /** A folder's name for the dropdown: "Music/Albums/" -> "Music / Albums" */
    fun folderLabel(folder: String): String =
        folder.trimEnd('/').ifEmpty { "Internal storage" }.replace("/", " / ")
}
