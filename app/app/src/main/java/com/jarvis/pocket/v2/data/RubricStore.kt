package com.jarvis.pocket.v2.data

import android.content.Context
import com.jarvis.pocket.v2.domain.scoring.RubricJson
import com.jarvis.pocket.v2.domain.scoring.RubricPresets
import com.jarvis.pocket.v2.domain.scoring.ScoringPluginState
import com.jarvis.pocket.v2.domain.scoring.ScoringRubric
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

/**
 * 独立评分插件仓库：
 * - 总开关可彻底关闭/开启整个评分与红旗能力；
 * - 评分方案（Rubric）以 JSON 独立存储在 filesDir/rubrics/ 下，支持自由增删维度、调权重、改档位与导入导出。
 */
object RubricStore {

    private const val SP = "jarvis_v2_prefs"
    private const val DIR = "rubrics"

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private fun bump() {
        _revision.value = System.nanoTime()
    }

    private fun dir(ctx: Context): File =
        File(ctx.applicationContext.filesDir, DIR).apply { mkdirs() }

    private fun ensureSeeded(ctx: Context) {
        val d = dir(ctx)
        val marker = File(d, ".seeded_v2_6")
        if (marker.exists()) return
        val builtInIds = LinkedHashSet<String>()
        for (r in RubricPresets.all()) {
            builtInIds.add(r.id)
            // V2.6 刷新 7 套内置评分方案（取消红旗双重扣分 + 更新档位），绝不触碰用户自建 rubric_* 文件
            File(d, "${r.id}.rubric.json").writeText(RubricJson.toJson(r).toString(2), Charsets.UTF_8)
        }
        val allIds = (d.listFiles() ?: emptyArray())
            .filter { it.name.endsWith(".rubric.json") }
            .map { it.name.removeSuffix(".rubric.json") }
        val enabledSet = LinkedHashSet(builtInIds)
        val existingCustom = SettingsStore.enabledRubricIds(ctx, allIds)
            .filter { it !in builtInIds }
        enabledSet.addAll(existingCustom)
        SettingsStore.setEnabledRubricIds(ctx, enabledSet)
        runCatching { marker.writeText("1") }
    }

    fun pluginState(ctx: Context): ScoringPluginState {
        val p = ctx.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)
        return ScoringPluginState(
            enabled = p.getBoolean("scoring_plugin_enabled", true),
            activeRubricId = p.getString("scoring_active_rubric", RubricPresets.ID_DAILY_BALANCED)
                ?: RubricPresets.ID_DAILY_BALANCED
        )
    }

    fun setPluginEnabled(ctx: Context, enabled: Boolean) {
        ctx.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE).edit()
            .putBoolean("scoring_plugin_enabled", enabled)
            .apply()
        bump()
    }

    fun setActiveRubric(ctx: Context, rubricId: String) {
        ctx.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE).edit()
            .putString("scoring_active_rubric", rubricId)
            .apply()
        bump()
    }

    fun all(ctx: Context): List<ScoringRubric> {
        ensureSeeded(ctx)
        val rawList = ArrayList<ScoringRubric>()
        for (f in dir(ctx).listFiles() ?: emptyArray()) {
            if (!f.name.endsWith(".rubric.json")) continue
            runCatching {
                val obj = JSONObject(f.readText(Charsets.UTF_8))
                RubricJson.fromJson(obj)?.let { rawList.add(it) }
            }
        }
        val enabledSet = SettingsStore.enabledRubricIds(ctx, rawList.map { it.id })
        return rawList.map { it.copy(enabled = it.id in enabledSet) }.sortedWith(
            compareByDescending<ScoringRubric> { it.id == RubricPresets.ID_DAILY_BALANCED }
                .thenByDescending { it.builtIn }
                .thenBy { it.name }
        )
    }

    fun setEnabled(ctx: Context, id: String, enabled: Boolean): Boolean {
        val list = all(ctx)
        val cur = SettingsStore.enabledRubricIds(ctx, list.map { it.id }).toMutableSet()
        if (enabled) {
            cur.add(id)
        } else {
            if (cur.size <= 1 && id in cur) return false
            cur.remove(id)
        }
        SettingsStore.setEnabledRubricIds(ctx, cur)
        bump()
        return true
    }

    fun activeRubric(ctx: Context): ScoringRubric {
        val st = pluginState(ctx)
        val list = all(ctx)
        return list.firstOrNull { it.id == st.activeRubricId }
            ?: list.firstOrNull()
            ?: RubricPresets.all().first()
    }

    fun save(ctx: Context, rubric: ScoringRubric) {
        ensureSeeded(ctx)
        val target = File(dir(ctx), "${rubric.id}.rubric.json")
        val isNew = !target.exists()
        target.writeText(RubricJson.toJson(rubric).toString(2), Charsets.UTF_8)
        if (isNew) {
            val allIds = (dir(ctx).listFiles() ?: emptyArray())
                .filter { it.name.endsWith(".rubric.json") }
                .map { it.name.removeSuffix(".rubric.json") }
            val cur = SettingsStore.enabledRubricIds(ctx, allIds).toMutableSet()
            cur.add(rubric.id)
            SettingsStore.setEnabledRubricIds(ctx, cur)
        }
        bump()
    }

    fun delete(ctx: Context, id: String): Boolean {
        val all = all(ctx)
        if (all.size <= 1) return false
        val target = File(dir(ctx), "$id.rubric.json")
        if (target.exists()) target.delete()
        val remainingIds = all.filter { it.id != id }.map { it.id }
        val curEnabled = SettingsStore.enabledRubricIds(ctx, all.map { it.id }).toMutableSet()
        curEnabled.remove(id)
        if (curEnabled.isEmpty() && remainingIds.isNotEmpty()) curEnabled.add(remainingIds.first())
        SettingsStore.setEnabledRubricIds(ctx, curEnabled)
        if (pluginState(ctx).activeRubricId == id) {
            val next = remainingIds.firstOrNull() ?: RubricPresets.ID_DAILY_BALANCED
            setActiveRubric(ctx, next)
        }
        bump()
        return true
    }

    fun resetBuiltIns(ctx: Context) {
        for (r in RubricPresets.all()) {
            File(dir(ctx), "${r.id}.rubric.json")
                .writeText(RubricJson.toJson(r).toString(2), Charsets.UTF_8)
        }
        bump()
    }

    fun newId(): String = "rubric_" + System.currentTimeMillis()
}
