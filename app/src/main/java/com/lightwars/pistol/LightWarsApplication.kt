package com.lightwars.pistol

import android.app.ActivityManager
import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log

class LightWarsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            manager.runningAppProcesses
                ?.firstOrNull { it.pid == Process.myPid() }
                ?.processName
        }
        if (processName == "$packageName:crash") return

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val report = Log.getStackTraceString(error)
                startActivity(
                    Intent(this, CrashReportActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        .putExtra(CrashReportActivity.EXTRA_STACK_TRACE, report)
                )
                Thread.sleep(300)
            } catch (handlerError: Throwable) {
                Log.e(TAG, "Could not display the crash report.", handlerError)
            } finally {
                previousHandler?.uncaughtException(thread, error)
            }
        }
    }

    private companion object {
        const val TAG = "LightWarsCrash"
    }
}
