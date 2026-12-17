package com.aiediting.promax
import android.app.Application
import android.content.Intent

class ProMaxApp : Application() {
    companion object {
        val errorLogs = mutableListOf<String>()
        fun logError(source: String, msg: String) {
            errorLogs.add(0, "[$source]\n$msg")
        }
    }
    override fun onCreate() {
        super.onCreate()
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val stack = android.util.Log.getStackTraceString(throwable)
            logError("System Crash (${thread.name})", stack)
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra("CRASH_REPORT", stack)
            }
            startActivity(intent)
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }
}