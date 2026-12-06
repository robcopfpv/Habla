package app.habla

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * If the app ever crashes, saves what happened so the next launch can show it
 * and the person can copy it into a bug report.
 */
object CrashLog {
    private const val FILE = "last_crash.txt"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                File(appContext.filesDir, FILE).writeText(describe(error, "thread ${thread.name}"))
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Returns the saved crash report once, then forgets it. */
    fun takeLast(context: Context): String? {
        val file = File(context.filesDir, FILE)
        if (!file.exists()) return null
        val text = file.readText()
        file.delete()
        return text
    }

    fun describe(error: Throwable, where: String): String {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        return buildString {
            append("Habla ").append(BuildConfigInfo.versionName).append(" · ")
            append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            append("Where: ").append(where).append('\n')
            append(sw.toString().lineSequence().take(40).joinToString("\n"))
        }
    }
}

/** Version info without needing the generated BuildConfig class. */
object BuildConfigInfo {
    var versionName: String = "?"
}
