package com.jarvis.pocket.v2

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.jarvis.pocket.v2.capture.FloatingOrbService
import com.jarvis.pocket.v2.capture.ReadAccessibilityService
import com.jarvis.pocket.v2.data.SettingsStore
import com.jarvis.pocket.v2.util.Logx
import com.jarvis.pocket.v2.util.MediaFiles
import java.util.concurrent.Executors

class JarvisApp : Application() {

    private val bgInit = Executors.newSingleThreadExecutor { r ->
        Thread(r, "jarvis-v2-init").apply { isDaemon = true }
    }

    override fun onCreate() {
        super.onCreate()
        Logx.init(this)
        SettingsStore.ensureV26DefaultsMigrated(this)
        bgInit.execute { MediaFiles.cleanupUnreferenced(this, 7) }

        var activeCount = 0
        val mainHandler = Handler(Looper.getMainLooper())
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var offTask: Runnable? = null
            override fun onActivityStarted(activity: Activity) {
                offTask?.let { mainHandler.removeCallbacks(it) }
                offTask = null
                if (activeCount == 0) ReadAccessibilityService.autoToggle(this@JarvisApp, true)
                activeCount++
            }
            override fun onActivityStopped(activity: Activity) {
                activeCount--
                if (activeCount > 0) return
                val task = Runnable {
                    if (FloatingOrbService.instance != null || !SettingsStore.isOrbDismissed(this@JarvisApp)) return@Runnable
                    ReadAccessibilityService.autoToggle(this@JarvisApp, false)
                }
                offTask = task
                mainHandler.postDelayed(task, 5 * 60_000L)
            }
            override fun onActivityCreated(a: Activity, s: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, out: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })

        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Logx.e("CRASH ${t.name}: ${e.javaClass.simpleName}: ${e.message}")
            prev?.uncaughtException(t, e)
        }
    }
}
