package com.example.jonathan.testkiosk.kiosk

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import com.example.jonathan.testkiosk.MainActivity
import kotlin.system.exitProcess

/**
 * Uncaught exception watchdog that automatically relaunches [MainActivity] if the kiosk app
 * encounters an unexpected crash.
 *
 * Includes a crash-loop guard (minimum interval between automatic restarts) so a deterministic
 * startup crash will not trap the device in an infinite instant restart loop.
 */
class KioskUncaughtExceptionHandler private constructor(
    private val appContext: Context,
    private val previousHandler: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        Log.e(TAG, "Uncaught exception on thread ${thread.name}; scheduling kiosk recovery", throwable)

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastCrashTime = prefs.getLong(KEY_LAST_CRASH_MS, 0L)

        // Only auto-schedule a restart if we are not crashing repeatedly within the backoff window.
        if (now - lastCrashTime >= MIN_RESTART_INTERVAL_MS) {
            // Synchronous commit is intentional so the timestamp persists before killProcess().
            prefs.edit(commit = true) { putLong(KEY_LAST_CRASH_MS, now) }
            scheduleKioskRestart()
            Process.killProcess(Process.myPid())
            exitProcess(2)
        } else {
            Log.e(TAG, "Crash loop detected; delegating to default uncaught exception handler")
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    /** Schedules an alarm to relaunch [MainActivity] after [RESTART_DELAY_MS]. */
    private fun scheduleKioskRestart() {
        val restartIntent = Intent(appContext, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            RESTART_REQUEST_CODE,
            restartIntent,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.set(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + RESTART_DELAY_MS,
            pendingIntent
        )
    }

    companion object {
        private const val TAG = "KioskCrashWatchdog"
        private const val PREFS_NAME = "kiosk_crash_watchdog"
        private const val KEY_LAST_CRASH_MS = "last_crash_timestamp_ms"
        private const val RESTART_REQUEST_CODE = 4201
        private const val RESTART_DELAY_MS = 1_500L
        private const val MIN_RESTART_INTERVAL_MS = 10_000L

        /**
         * Installs this handler as the process-wide default uncaught exception handler if it is
         * not already installed.
         */
        fun install(context: Context) {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current is KioskUncaughtExceptionHandler) return
            Thread.setDefaultUncaughtExceptionHandler(
                KioskUncaughtExceptionHandler(context.applicationContext, current)
            )
        }
    }
}
