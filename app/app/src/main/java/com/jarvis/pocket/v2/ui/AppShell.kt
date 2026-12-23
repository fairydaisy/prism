package com.jarvis.pocket.v2.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jarvis.pocket.v2.domain.importer.V1ConfigImporter
import com.jarvis.pocket.v2.ui.card.CardDetailScreen
import com.jarvis.pocket.v2.ui.inbox.InboxScreen
import com.jarvis.pocket.v2.ui.settings.SettingsScreen
import com.jarvis.pocket.v2.ui.studio.StudioScreen
import com.jarvis.pocket.v2.ui.theme.JarvisTheme

sealed class ActiveRoute {
    data object MainTabs : ActiveRoute()
    data class CardDetail(val itemId: Long, val isDemo: Boolean = false) : ActiveRoute()
}

@Composable
fun AppShell(
    vm: AppViewModel,
    deepLinkItemId: Long,
    onConsumedDeepLink: () -> Unit,
    pendingImportJson: String? = null,
    onConsumedImportJson: () -> Unit = {}
) {
    val c = JarvisTheme.colors
    val ui by vm.ui.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var route by remember { mutableStateOf<ActiveRoute>(ActiveRoute.MainTabs) }

    val parsedImportBundle = remember(pendingImportJson) {
        pendingImportJson?.let { V1ConfigImporter.parse(it).getOrNull() }
    }
    LaunchedEffect(pendingImportJson, parsedImportBundle) {
        if (!pendingImportJson.isNullOrBlank() && parsedImportBundle == null) {
            vm.showToast("配置包格式无效，无法导入")
            onConsumedImportJson()
        }
    }

    LaunchedEffect(deepLinkItemId) {
        if (deepLinkItemId > 0L) {
            route = ActiveRoute.CardDetail(deepLinkItemId)
            onConsumedDeepLink()
        }
    }

    LaunchedEffect(ui.toastMessage) {
        val msg = ui.toastMessage ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        vm.consumeToast()
    }

    when (val r = route) {
        is ActiveRoute.CardDetail -> {
            BackHandler { route = ActiveRoute.MainTabs }
            CardDetailScreen(
                itemId = r.itemId,
                isDemo = r.isDemo,
                ui = ui,
                vm = vm,
                onBack = { route = ActiveRoute.MainTabs }
            )
        }
        ActiveRoute.MainTabs -> {
            Scaffold(
                containerColor = c.canvas,
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    Column {
                        HorizontalDivider(thickness = 0.5.dp, color = c.hairline)
                        NavigationBar(
                            containerColor = c.canvas,
                            tonalElevation = 0.dp
                        ) {
                            val colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = c.accent,
                                selectedTextColor = c.accent,
                                indicatorColor = c.accentSoft,
                                unselectedIconColor = c.textMuted,
                                unselectedTextColor = c.textMuted
                            )
                            NavigationBarItem(
                                selected = tab == 0,
                                onClick = { tab = 0 },
                                icon = { Icon(Icons.Rounded.Inbox, null) },
                                label = { Text("收件箱") },
                                colors = colors
                            )
                            NavigationBarItem(
                                selected = tab == 1,
                                onClick = { tab = 1 },
                                icon = { Icon(Icons.Rounded.Tune, null) },
                                label = { Text("工作台") },
                                colors = colors
                            )
                            NavigationBarItem(
                                selected = tab == 2,
                                onClick = { tab = 2 },
                                icon = { Icon(Icons.Rounded.Settings, null) },
                                label = { Text("设置") },
                                colors = colors
                            )
                        }
                    }
                }
            ) { padding ->
                Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                    when (tab) {
                        0 -> InboxScreen(
                            ui = ui,
                            vm = vm,
                            onOpenCard = { id -> route = ActiveRoute.CardDetail(id) },
                            onOpenDemo = { route = ActiveRoute.CardDetail(-99L, isDemo = true) },
                            onGoSettings = { tab = 2 }
                        )
                        1 -> StudioScreen(ui = ui, vm = vm)
                        else -> SettingsScreen(ui = ui, vm = vm)
                    }
                }
            }
        }
    }

    if (pendingImportJson != null && parsedImportBundle != null) {
        val summary = remember(parsedImportBundle) { V1ConfigImporter.summarize(parsedImportBundle) }
        AlertDialog(
            onDismissRequest = onConsumedImportJson,
            title = { Text("导入棱镜配置包？") },
            text = {
                Text(
                    text = "$summary\n\n确认导入后将覆盖同名设置与技能，本地历史记录不受影响。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary
                )
            },
            confirmButton = {
                Button(onClick = {
                    val raw = pendingImportJson
                    onConsumedImportJson()
                    vm.importConfigJsonText(raw)
                }) { Text("确认导入") }
            },
            dismissButton = {
                TextButton(onClick = onConsumedImportJson) { Text("取消") }
            }
        )
    }
}
