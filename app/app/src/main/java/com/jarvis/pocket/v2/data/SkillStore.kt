package com.jarvis.pocket.v2.data

import android.content.Context
import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.skill.SkillText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

object SkillStore {

    private const val DIR = "skills"
    private const val EXT = ".skill"

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private fun bump() {
        _revision.value = System.nanoTime()
    }

    private fun dir(ctx: Context): File =
        File(ctx.applicationContext.filesDir, DIR).apply { mkdirs() }

    private fun ensureSeeded(ctx: Context) {
        val d = dir(ctx)
        val marker = File(d, ".seeded_v2_1")
        if (marker.exists()) return
        try {
            val names = ctx.assets.list("skills") ?: return
            for (n in names) {
                if (!n.endsWith(".json")) continue
                val raw = ctx.assets.open("skills/$n").bufferedReader().use { it.readText() }
                val parsed = SkillText.fromAssetJson(raw) ?: continue
                // 默认激活「通用深度解析」作为首选默认技能
                val s = if (parsed.id == "analyze_universal") parsed.copy(enabled = true)
                else parsed.copy(enabled = false)
                val f = File(d, "${s.id}$EXT")
                if (!f.exists()) f.writeText(SkillText.toText(s), Charsets.UTF_8)
            }
            if (SettingsStore.activeSkillId(ctx).isBlank()) {
                val pref = if (File(d, "analyze_universal$EXT").exists()) "analyze_universal" else "dissect_argument"
                SettingsStore.setActiveSkillId(ctx, pref)
            }
            marker.writeText("1")
        } catch (_: Exception) {
        }
    }

    fun all(ctx: Context): List<Skill> {
        ensureSeeded(ctx)
        val activeId = SettingsStore.activeSkillId(ctx)
        val rawList = ArrayList<Skill>()
        for (f in dir(ctx).listFiles() ?: emptyArray()) {
            if (!f.name.endsWith(EXT)) continue
            runCatching {
                val id = f.name.removeSuffix(EXT)
                val s = SkillText.parse(f.readText(Charsets.UTF_8), id)
                if (s != null) rawList.add(s)
            }
        }
        val enabledSet = SettingsStore.enabledSkillIds(ctx, rawList.map { it.id })
        return rawList.map { it.copy(enabled = it.id in enabledSet) }.sortedWith(
            compareByDescending<Skill> { it.id == activeId }
                .thenByDescending { it.id == "analyze_universal" }
                .thenBy { it.name }
        )
    }

    fun get(ctx: Context, id: String): Skill? = all(ctx).firstOrNull { it.id == id }

    /** 手动模式单选：只切换当前生效技能，不清空智能匹配的多选启用集合。 */
    fun activate(ctx: Context, id: String) {
        SettingsStore.setActiveSkillId(ctx, id)
        bump()
    }

    /** 智能匹配模式多选：至少保留 1 条启用。 */
    fun setEnabled(ctx: Context, id: String, enabled: Boolean): Boolean {
        val list = all(ctx)
        val cur = SettingsStore.enabledSkillIds(ctx, list.map { it.id }).toMutableSet()
        if (enabled) {
            cur.add(id)
        } else {
            if (cur.size <= 1 && id in cur) return false
            cur.remove(id)
        }
        SettingsStore.setEnabledSkillIds(ctx, cur)
        bump()
        return true
    }

    fun save(ctx: Context, skill: Skill) {
        ensureSeeded(ctx)
        val file = File(dir(ctx), "${skill.id}$EXT")
        val isNew = !file.exists()
        file.writeText(SkillText.toText(skill), Charsets.UTF_8)
        if (isNew) {
            val allIds = (dir(ctx).listFiles() ?: emptyArray())
                .filter { it.name.endsWith(EXT) }
                .map { it.name.removeSuffix(EXT) }
            val cur = SettingsStore.enabledSkillIds(ctx, allIds).toMutableSet()
            cur.add(skill.id)
            SettingsStore.setEnabledSkillIds(ctx, cur)
        }
        if (skill.enabled && SettingsStore.activeSkillId(ctx).isBlank()) {
            SettingsStore.setActiveSkillId(ctx, skill.id)
        }
        bump()
    }

    fun delete(ctx: Context, id: String): Boolean {
        val list = all(ctx)
        if (list.size <= 1) return false
        val f = File(dir(ctx), "$id$EXT")
        if (f.exists()) f.delete()
        val remainingIds = list.filter { it.id != id }.map { it.id }
        val curEnabled = SettingsStore.enabledSkillIds(ctx, list.map { it.id }).toMutableSet()
        curEnabled.remove(id)
        if (curEnabled.isEmpty() && remainingIds.isNotEmpty()) curEnabled.add(remainingIds.first())
        SettingsStore.setEnabledSkillIds(ctx, curEnabled)
        if (SettingsStore.activeSkillId(ctx) == id) {
            val next = remainingIds.firstOrNull().orEmpty()
            if (next.isNotBlank()) SettingsStore.setActiveSkillId(ctx, next)
        }
        bump()
        return true
    }

    fun newId(): String = "custom_" + System.currentTimeMillis()
}
