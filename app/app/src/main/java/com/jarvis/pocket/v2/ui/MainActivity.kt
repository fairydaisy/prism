package com.jarvis.pocket.v2.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import com.jarvis.pocket.v2.capture.FloatingOrbService
import com.jarvis.pocket.v2.capture.ReadAccessibilityService
import com.jarvis.pocket.v2.data.SettingsStore
import com.jarvis.pocket.v2.ui.theme.JarvisV2Theme
import com.jarvis.pocket.v2.util.MediaFiles
import com.jarvis.pocket.v2.util.Notifier
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()
    private var deepLinkItemId by mutableLongStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        deepLinkItemId = intent?.getLongExtra(Notifier.EXTRA_ITEM_ID, -1L) ?: -1L
        applyLaunchAutomation(isColdLaunch = true)
        Executors.newSingleThreadExecutor().execute {
            MediaFiles.cleanupUnreferenced(applicationContext, days = 3)
        }
        setContent {
            JarvisV2Theme {
                AppShell(
                    vm = vm,
                    deepLinkItemId = deepLinkItemId,
                    onConsumedDeepLink = { deepLinkItemId = -1L }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val id = intent.getLongExtra(Notifier.EXTRA_ITEM_ID, -1L)
        if (id > 0L) deepLinkItemId = id
    }

    override fun onResume() {
        super.onResume()
        applyLaunchAutomation(isColdLaunch = false)
        vm.refreshRuntimeStatus()
        vm.reloadAll()
    }

    private fun applyLaunchAutomation(isColdLaunch: Boolean) {
        val auto = SettingsStore.automation(this)
        if (auto.autoOrbOnLaunch && FloatingOrbService.canOverlay(this)) {
            if (isColdLaunch) SettingsStore.setOrbDismissed(this, false)
            if (FloatingOrbService.instance == null && !SettingsStore.isOrbDismissed(this)) {
                runCatching { startService(Intent(this, FloatingOrbService::class.java)) }
            }
        }
        // 只自动开启无障碍通道供悬浮球点按用，不强制开启「切入应用自动读」
        if (auto.autoReadOnLaunch && !ReadAccessibilityService.isEnabled(this)) {
            ReadAccessibilityService.autoToggle(this, true)
        }
    }
}
