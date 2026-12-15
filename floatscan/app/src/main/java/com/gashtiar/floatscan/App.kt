package com.gashtiar.floatscan

import android.app.Application
import java.io.File

/** Saves any crash to a file so the app can show what went wrong the next time it opens. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { File(filesDir, "crash.txt").writeText(android.util.Log.getStackTraceString(e).take(4000)) }
            prev?.uncaughtException(t, e)
        }
    }
}
