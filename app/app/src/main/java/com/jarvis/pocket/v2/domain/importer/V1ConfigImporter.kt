package com.jarvis.pocket.v2.domain.importer

import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.NoteSyncConfig
import com.jarvis.pocket.v2.domain.model.NoteSyncMode
import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind
import com.jarvis.pocket.v2.domain.skill.SkillText
import org.json.JSONObject

data class ImportedV1Bundle(
    val presets: List<ModelPreset>,
    val currentPresetId: String,
    val vision: VisionConfig?,
    val parseEndpoint: String,
    val zhihuCookie: String,
    val xhsCookie: String,
    val autoRead: Boolean?,
    val noteSync: NoteSyncConfig?,
    val skills: List<Skill>,
    val activeSkillId: String
)

/**
 * 兼容解析旧版 V1 导出的 `dafeiyu-config.json`（schema = "dafeiyu-config/1"），
 * 方便用户在新版 V2 并存安装后一键迁移原有 API Key、Cookie、笔记联动与自定义技能。
 */
object V1ConfigImporter {

    fun parse(rawJson: String): Result<ImportedV1Bundle> {
        return try {
            val root = JSONObject(rawJson)
            val schema = root.optString("schema")
            if (!schema.startsWith("dafeiyu")) {
                return Result.failure(IllegalArgumentException("不支持的配置文件类型：$schema"))
            }
            val presets = ArrayList<ModelPreset>()
            val pArr = root.optJSONArray("presets")
            if (pArr != null) {
                for (i in 0 until pArr.length()) {
                    val o = pArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isBlank()) continue
                    presets.add(
                        ModelPreset(
                            id = id,
                            name = o.optString("name", id).trim(),
                            baseUrl = o.optString("baseUrl").trim(),
                            apiKey = o.optString("apiKey").trim(),
                            model = o.optString("model").trim()
                        )
                    )
                }
            }

            val vision = root.optJSONObject("vision")?.let { v ->
                val reuse = v.optBoolean("reuseMain", false)
                val base = v.optString("baseUrl").trim()
                val key = v.optString("apiKey").trim()
                val model = v.optString("model").trim()
                val kind = when {
                    reuse || model.contains("deepseek", true) -> VisionProviderKind.DEEPSEEK_REUSE
                    base.contains("bigmodel.cn", true) || model.contains("glm", true) -> VisionProviderKind.ZHIPU_FREE
                    base.contains("siliconflow", true) -> VisionProviderKind.SILICONFLOW
                    base.isNotBlank() && key.isNotBlank() -> VisionProviderKind.CUSTOM
                    else -> VisionProviderKind.OCR_ONLY
                }
                VisionConfig(kind = kind, baseUrl = base, apiKey = key, model = model)
            }

            val resolve = root.optJSONObject("resolve")
            val note = root.optJSONObject("noteSync")?.let { n ->
                val mode = when (n.optString("mode").lowercase()) {
                    "obsidian" -> NoteSyncMode.OBSIDIAN
                    "flomo" -> NoteSyncMode.FLOMO
                    "webhook" -> NoteSyncMode.WEBHOOK
                    else -> NoteSyncMode.NONE
                }
                NoteSyncConfig(
                    mode = mode,
                    obsidianVault = n.optString("obsidianVault"),
                    obsidianFolder = n.optString("obsidianFolder", "大肥鱼"),
                    flomoUrl = n.optString("flomoUrl"),
                    webhookUrl = n.optString("webhookUrl"),
                    webhookToken = n.optString("webhookToken"),
                    autoHigh = n.optBoolean("autoHigh", false)
                )
            }

            val skills = ArrayList<Skill>()
            val sArr = root.optJSONArray("skills")
            if (sArr != null) {
                for (i in 0 until sArr.length()) {
                    val o = sArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val text = o.optString("text")
                    if (id.isNotBlank() && text.isNotBlank()) {
                        SkillText.parse(text, id)?.let { skills.add(it) }
                    }
                }
            }

            val activeSkillId = root.optJSONObject("skillPrefs")?.optString("default").orEmpty().ifBlank {
                skills.firstOrNull { it.enabled }?.id.orEmpty()
            }

            Result.success(
                ImportedV1Bundle(
                    presets = presets,
                    currentPresetId = root.optString("presetCurrent"),
                    vision = vision,
                    parseEndpoint = resolve?.optString("endpoint").orEmpty(),
                    zhihuCookie = resolve?.optString("zhihuCookie").orEmpty(),
                    xhsCookie = resolve?.optString("xhsCookie").orEmpty(),
                    autoRead = if (root.has("autoRead")) root.optBoolean("autoRead", false) else null,
                    noteSync = note,
                    skills = skills,
                    activeSkillId = activeSkillId
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
