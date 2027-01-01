package com.engplayer.app

import android.app.Application
import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CroxtvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        runCatching {
            val t = CrashLog.take(this) ?: return@runCatching
            CrashLog.save(this, t)
            val l = t.lines()
            val i = l.indexOfFirst { it.contains("Exception") || it.contains("Error") }
            val first = if (i >= 0) l[i] + " " + l.getOrNull(i + 1).orEmpty().trim() else l.take(2).joinToString(" ")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                android.widget.Toast.makeText(this, "Çökme: " + first, android.widget.Toast.LENGTH_LONG).show() }
        }
    }
}

object CrashLog {
    private fun f(c: Context) = File(c.filesDir, "crash.txt")
    fun install(ctx: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
                val s = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) +
                    "  SDK " + android.os.Build.VERSION.SDK_INT + " " + android.os.Build.MODEL + "\n" + sw.toString()
                f(ctx).writeText(s.take(8000))
            }
            prev?.uncaughtException(t, e)
        }
    }
    fun save(c: Context, text: String) { runCatching { f(c).writeText(text) } }
    fun take(c: Context): String? = runCatching { f(c).takeIf { it.exists() }?.readText()?.also { f(c).delete() } }.getOrNull()
}
