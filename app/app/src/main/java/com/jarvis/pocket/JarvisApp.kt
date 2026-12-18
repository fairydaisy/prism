package com.jarvis.pocket

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.jarvis.pocket.util.Logx

class JarvisApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Logx.init(this)
        try {
            com.jarvis.pocket.skill.Migrate.run(this)
        } catch (e: Exception) {
            Logx.e("技能迁移失败：${e.message}")
        }
        // 旧版明文 Key/Cookie 在首次启动时原地加密（完成后打标记，避免每次冷启动主线程重复加密写盘）
        val sp = getSharedPreferences("jarvis", MODE_PRIVATE)
        if (!sp.getBoolean("sec_migrated_v1", false)) {
            try {
                com.jarvis.pocket.data.Presets.saveAll(this, com.jarvis.pocket.data.Presets.list(this))
                val vRaw = com.jarvis.pocket.data.Vision.raw(this)
                com.jarvis.pocket.data.Vision.save(this, vRaw)
                com.jarvis.pocket.data.Settings.setZhihuCookie(this, com.jarvis.pocket.data.Settings.zhihuCookie(this))
                com.jarvis.pocket.data.Settings.setXhsCookie(this, com.jarvis.pocket.data.Settings.xhsCookie(this))
                sp.edit().putBoolean("sec_migrated_v1", true).apply()
            } catch (e: Exception) {
                Logx.e("密钥加密迁移失败：${e.message}")
            }
        }
        // 清掉没被记录引用的旧截图，别让图片一直堆在私有目录
        com.jarvis.pocket.util.AppExecutors.io.execute {
            try {
                com.jarvis.pocket.data.Db.get(this).normalizeLegacy()
                com.jarvis.pocket.util.Media.cleanupOld(this, 7)
            } catch (_: Exception) {
            }
        }

        // 读屏随 App 开/关：前台时打开无障碍服务，退出时关掉。
        val a11y = com.jarvis.pocket.capture.ReadService
        var depth = 0
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var offTask: Runnable? = null

            override fun onActivityStarted(activity: Activity) {
                offTask?.let { main.removeCallbacks(it) }
                offTask = null
                if (depth == 0) a11y.autoOn(this@JarvisApp)
                depth++
            }

            override fun onActivityStopped(activity: Activity) {
                depth--
                if (depth > 0) return
                // 离开 5 分钟后仅在桌宠已主动收起时关闭读屏，防止悬浮桌宠还在工作时读屏突然失效
                val t = Runnable {
                    if (com.jarvis.pocket.pet.PetService.instance != null ||
                        !com.jarvis.pocket.pet.PetService.isDismissed(this@JarvisApp)
                    ) {
                        return@Runnable
                    }
                    a11y.autoOff(this@JarvisApp)
                }
                offTask = t
                main.postDelayed(t, 5 * 60 * 1000L)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Logx.e(
                "CRASH in ${t.name}: ${e.javaClass.simpleName}: ${e.message}\n" +
                    e.stackTrace.take(12).joinToString("\n") { "    at $it" }
            )
            prev?.uncaughtException(t, e)
        }
        Logx.i("app 启动，pid=${android.os.Process.myPid()}")
    }
}
