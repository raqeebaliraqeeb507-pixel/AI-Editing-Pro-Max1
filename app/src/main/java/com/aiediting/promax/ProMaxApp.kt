package com.aiediting.promax
import android.app.Application

class ProMaxApp : Application() {
    companion object {
        val errorLogs = mutableListOf<String>()
        fun logError(src: String, msg: String) {
            errorLogs.add(0, "[$src]\n$msg")
        }
    }
    override fun onCreate() {
        super.onCreate()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            logError("Crash (${t.name})", android.util.Log.getStackTraceString(e))
            old?.uncaughtException(t, e)
        }
    }
}