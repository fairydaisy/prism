package com.jarvis.pocket.v2.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jarvis.pocket.v2.capture.FloatingOrbService
import com.jarvis.pocket.v2.capture.ReadAccessibilityService
import com.jarvis.pocket.v2.data.SettingsStore
import com.jarvis.pocket.v2.domain.importer.V1ConfigImporter
import com.jarvis.pocket.v2.ui.theme.JarvisV2Theme
import com.jarvis.pocket.v2.util.MediaFiles
import com.jarvis.pocket.v2.util.Notifier
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_IMPORT_CONFIG_JSON = "extra_import_config_json"
        private const val MAX_CONFIG_BYTES = 512 * 1024
    }

    private val vm: AppViewModel by viewModels()
    private var deepLinkItemId by mutableLongStateOf(-1L)
    private var pendingImportJson by mutableStateOf<String?>(null)
    private val ioExec = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        applyLaunchAutomation(isColdLaunch = true)
        ioExec.execute {
            MediaFiles.cleanupUnreferenced(applicationContext, days = 3)
        }
        setContent {
            JarvisV2Theme {
                AppShell(
                    vm = vm,
                    deepLinkItemId = deepLinkItemId,
                    onConsumedDeepLink = { deepLinkItemId = -1L },
                    pendingImportJson = pendingImportJson,
                    onConsumedImportJson = { pendingImportJson = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val id = intent.getLongExtra(Notifier.EXTRA_ITEM_ID, -1L)
        if (id > 0L) deepLinkItemId = id

        val forwarded = intent.getStringExtra(EXTRA_IMPORT_CONFIG_JSON)
        if (!forwarded.isNullOrBlank() && V1ConfigImporter.looksLikeConfigJson(forwarded)) {
            intent.removeExtra(EXTRA_IMPORT_CONFIG_JSON)
            pendingImportJson = forwarded
            return
        }

        if (intent.action == Intent.ACTION_VIEW) {
            val uri: Uri = intent.data ?: return
            ioExec.execute {
                val raw = readBoundedText(uri)
                if (raw != null && V1ConfigImporter.looksLikeConfigJson(raw)) {
                    runOnUiThread { pendingImportJson = raw }
                }
            }
        }
    }

    private fun readBoundedText(uri: Uri): String? {
        return runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(MAX_CONFIG_BYTES + 1)
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                if (total > MAX_CONFIG_BYTES) return null
                String(buf, 0, total, Charsets.UTF_8)
            }
        }.getOrNull()
    }

    override fun onResume() {
        super.onResume()
        applyLaunchAutomation(isColdLaunch = false)
        vm.refreshRuntimeStatus()
        vm.reloadAll()
    }

    override fun onDestroy() {
        ioExec.shutdown()
        super.onDestroy()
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
