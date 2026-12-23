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

    val CORE_SKILL_IDS: LinkedHashSet<String> = linkedSetOf(
        "promo_guard",
        "story_audit",
        "science_factcheck",
        "rigorous_dissect",
        "daily_reader",
        "news_verify",
        "atomic_card"
    )

    private val LEGACY_V1_SKILL_IDS: Set<String> = setOf(
        "analyze_claims",
        "audit_pitch",
        "dissect_argument",
        "rate_cognition",
        "reframe_models",
        "scan_fallacies",
        "steelman_check",
        "trace_argument",
        "trace_persuasion",
        "verdict_quick"
    )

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
        try {
            val isUpgrade = d.listFiles()?.any { it.name.endsWith(EXT) } == true
            val existingIds = (d.listFiles() ?: emptyArray())
                .filter { it.name.endsWith(EXT) }
                .map { it.name.removeSuffix(EXT) }
            val existingEnabledCustom = if (isUpgrade) {
                SettingsStore.enabledSkillIds(ctx, existingIds)
                    .filter { it !in LEGACY_V1_SKILL_IDS && it !in CORE_SKILL_IDS && it != "analyze_universal" }
                    .toSet()
            } else {
                emptySet()
            }

            // 清理 10 个旧版 V1 遗留技能，绝不触碰用户自建 custom_* 技能
            for (legacyId in LEGACY_V1_SKILL_IDS) {
                val lf = File(d, "$legacyId$EXT")
                if (lf.exists()) lf.delete()
            }

            val names = ctx.assets.list("skills") ?: return
            for (n in names) {
                if (!n.endsWith(".json")) continue
                val raw = ctx.assets.open("skills/$n").bufferedReader().use { it.readText() }
                val parsed = SkillText.fromAssetJson(raw) ?: continue
                val isCore = parsed.id in CORE_SKILL_IDS
                val s = parsed.copy(enabled = isCore)
                val f = File(d, "${s.id}$EXT")
                // 7 大核心技能刷新为 V2.6 极简版；通用深度解析仅在不存在时写入
                if (isCore || !f.exists()) {
                    f.writeText(SkillText.toText(s), Charsets.UTF_8)
                }
            }

            val defaultPool = LinkedHashSet<String>()
            defaultPool.addAll(CORE_SKILL_IDS.filter { File(d, "$it$EXT").exists() })
            defaultPool.addAll(existingEnabledCustom.filter { File(d, "$it$EXT").exists() })
            if (defaultPool.isNotEmpty()) {
                SettingsStore.setEnabledSkillIds(ctx, defaultPool)
            }

            val curActive = SettingsStore.activeSkillId(ctx)
            if (curActive.isBlank() || curActive in LEGACY_V1_SKILL_IDS || !File(d, "$curActive$EXT").exists()) {
                val pref = if (File(d, "daily_reader$EXT").exists()) "daily_reader"
                else defaultPool.firstOrNull().orEmpty()
                if (pref.isNotBlank()) SettingsStore.setActiveSkillId(ctx, pref)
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
        val coreOrder = CORE_SKILL_IDS.toList()
        return rawList.map { it.copy(enabled = it.id in enabledSet) }.sortedWith(
            compareByDescending<Skill> { it.enabled }
                .thenBy { val idx = coreOrder.indexOf(it.id); if (idx >= 0) idx else 100 }
                .thenByDescending { it.id == activeId }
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
