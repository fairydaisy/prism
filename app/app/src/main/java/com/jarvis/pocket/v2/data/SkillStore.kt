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
        val out = ArrayList<Skill>()
        for (f in dir(ctx).listFiles() ?: emptyArray()) {
            if (!f.name.endsWith(EXT)) continue
            runCatching {
                val id = f.name.removeSuffix(EXT)
                val s = SkillText.parse(f.readText(Charsets.UTF_8), id)
                if (s != null) out.add(s.copy(enabled = s.id == activeId || s.enabled))
            }
        }
        return out.sortedWith(
            compareByDescending<Skill> { it.id == activeId }
                .thenByDescending { it.id == "analyze_universal" }
                .thenBy { it.name }
        )
    }

    fun get(ctx: Context, id: String): Skill? = all(ctx).firstOrNull { it.id == id }

    fun activate(ctx: Context, id: String) {
        val list = all(ctx)
        for (s in list) {
            val shouldEnable = s.id == id
            if (s.enabled != shouldEnable) {
                File(dir(ctx), "${s.id}$EXT").writeText(SkillText.toText(s.copy(enabled = shouldEnable)), Charsets.UTF_8)
            }
        }
        SettingsStore.setActiveSkillId(ctx, id)
        bump()
    }

    fun save(ctx: Context, skill: Skill) {
        ensureSeeded(ctx)
        File(dir(ctx), "${skill.id}$EXT").writeText(SkillText.toText(skill), Charsets.UTF_8)
        if (skill.enabled) SettingsStore.setActiveSkillId(ctx, skill.id)
        bump()
    }

    fun delete(ctx: Context, id: String): Boolean {
        val list = all(ctx)
        if (list.size <= 1) return false
        val f = File(dir(ctx), "$id$EXT")
        if (f.exists()) f.delete()
        if (SettingsStore.activeSkillId(ctx) == id) {
            val next = list.firstOrNull { it.id != id }?.id.orEmpty()
            if (next.isNotBlank()) activate(ctx, next)
        } else {
            bump()
        }
        return true
    }

    fun newId(): String = "custom_" + System.currentTimeMillis()
}
