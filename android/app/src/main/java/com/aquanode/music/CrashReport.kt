package com.aquanode.music

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.plus

/**
 * When the app closes unexpectedly, the next launch can say why: Android's own record of how the
 * process ended (a crash, a native crash, a freeze), the Java stack trace if there was one, and
 * the app's last few steps. Everything stays on the phone; the person can copy it if they like.
 */
object CrashReport {
    private lateinit var dir: File
    private val crumbs = ArrayDeque<String>()
    private val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun install(context: Context) {
        dir = File(context.filesDir, "diagnostics").apply { mkdirs() }
        // the steps of the run before this one stay readable (a crash leaves them behind)
        try {
            val steps = File(dir, "steps.txt")
            if (steps.exists()) steps.copyTo(File(dir, "steps_before.txt"), overwrite = true)
            steps.delete()
        } catch (_: Throwable) {}
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { File(dir, "java_crash.txt").writeText("Thread ${t.name}: $e\n") } catch (_: Throwable) {}
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                File(dir, "java_crash.txt").writeText("Thread ${t.name}\n$sw")
            } catch (_: Throwable) {}
            previous?.uncaughtException(t, e)
        }
    }

    /** a problem caught before it could close the app: noted, with where it happened */
    @Synchronized
    fun nonFatal(e: Throwable, where: String) {
        try {
            val sw = StringWriter()
            e.printStackTrace(PrintWriter(sw))
            val f = File(dir, "caught.txt")
            val old = if (f.exists()) f.readText().takeLast(6000) else ""
            f.writeText(old + "\n[${stamp.format(Date())}] $where\n" + sw.toString().take(4000))
            crumb("caught in $where: $e")
        } catch (_: Throwable) {}
    }

    /** Android's own crash log of this app (it may read its own) */
    private fun systemCrashLog(): String? = try {
        val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-b", "crash", "-v", "time", "-t", "400"))
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out.trim().takeIf { it.isNotEmpty() }?.takeLast(9000)
    } catch (_: Throwable) { null }

    /** one step of what the app was doing, kept on disk (a native crash leaves no trace of its own) */
    @Synchronized
    fun crumb(what: String) {
        try {
            crumbs.addLast("${stamp.format(Date())}  $what")
            while (crumbs.size > 40) crumbs.removeFirst()
            File(dir, "steps.txt").writeText(crumbs.joinToString("\n"))
        } catch (_: Throwable) {}
    }

    /** the report about the last time the app closed unexpectedly, once; null when there is none */
    fun pending(context: Context): String? {
        val prefs = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)
        val sb = StringBuilder()
        var found = false
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val info = am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull()
                val seen = prefs.getLong("seen", 0L)
                if (info != null && info.timestamp > seen &&
                    info.reason in setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR)) {
                    found = true
                    prefs.edit().putLong("seen", info.timestamp).apply()
                    val kind = when (info.reason) {
                        ApplicationExitInfo.REASON_CRASH -> "crash (Java)"
                        ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash (native)"
                        else -> "froze (not responding)"
                    }
                    sb.append("Aquanode Music ${BuildConfigInfo.version}, Android ${Build.VERSION.RELEASE} (${Build.MODEL})\n")
                    sb.append("When: ${Date(info.timestamp)}\nHow: $kind\n")
                    info.description?.let { sb.append("Android says: $it\n") }
                    if (info.reason == ApplicationExitInfo.REASON_ANR)
                        try {
                            info.traceInputStream?.use { s -> sb.append("\n--- where it hung ---\n").append(String(s.readBytes()).take(6000)) }
                        } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
        }
        val java = File(dir, "java_crash.txt")
        if (java.exists()) {
            found = true
            sb.append("\n--- stack trace ---\n").append(java.readText().take(8000))
            java.delete()
        }
        val caught = File(dir, "caught.txt")
        if (!found && !caught.exists()) return null
        if (!found) sb.append("Aquanode Music ${BuildConfigInfo.version}, Android ${Build.VERSION.RELEASE} (${Build.MODEL})\n")
        if (found) systemCrashLog()?.let { sb.append("\n--- Android's crash log ---\n").append(it) }
        if (caught.exists()) {
            sb.append("\n--- problems caught (the app went on) ---\n").append(caught.readText().takeLast(6000))
            caught.delete()
        }
        val steps = File(dir, "steps_before.txt")
        if (steps.exists()) sb.append("\n--- the app's last steps before ---\n").append(steps.readText())
        return sb.toString()
    }
}

/** (the version name, without BuildConfig) */
object BuildConfigInfo {
    var version = "?"
}

/** a main-thread scope whose failures are noted (CrashReport.nonFatal) instead of closing the app */
fun safeMainScope(name: String): kotlinx.coroutines.CoroutineScope =
    kotlinx.coroutines.MainScope() + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> CrashReport.nonFatal(e, name) }
