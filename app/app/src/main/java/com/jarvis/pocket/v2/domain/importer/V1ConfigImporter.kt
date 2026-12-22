package com.jarvis.pocket.v2.domain.importer

import com.jarvis.pocket.v2.domain.model.AutomationConfig
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.NoteSyncConfig
import com.jarvis.pocket.v2.domain.model.NoteSyncMode
import com.jarvis.pocket.v2.domain.model.OrbAppearance
import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.model.UnifiedProviderConfig
import com.jarvis.pocket.v2.domain.model.UnifiedProviderKind
import com.jarvis.pocket.v2.domain.model.VideoAudioMode
import com.jarvis.pocket.v2.domain.model.VideoParseConfig
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind
import com.jarvis.pocket.v2.domain.scoring.RubricJson
import com.jarvis.pocket.v2.domain.scoring.ScoringRubric
import com.jarvis.pocket.v2.domain.skill.SkillText
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchProviderKind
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
    val activeSkillId: String,
    val biliCookie: String = "",
    val automation: AutomationConfig? = null,
    val searchConfig: SearchConfig? = null,
    val videoConfig: VideoParseConfig? = null,
    val readWhitelist: Map<String, Boolean>? = null,
    val scoringPluginEnabled: Boolean? = null,
    val activeRubricId: String = "",
    val rubrics: List<ScoringRubric> = emptyList(),
    val orbStyle: OrbAppearance? = null,
    val enabledSkillIds: Set<String>? = null,
    val enabledRubricIds: Set<String>? = null,
    val unifiedProvider: UnifiedProviderConfig? = null,
    val autoCleanImages: Boolean? = null
)

/**
 * 兼容解析旧版 V1 (`dafeiyu-config/1`) 与新版 V2 全量备份 JSON，
 * 支持无缝迁移 API Key、Cookie、自动化、联网核查、视频解析、白名单、技能、评分方案与笔记联动。
 */
object V1ConfigImporter {

    fun parse(rawJson: String): Result<ImportedV1Bundle> {
        return try {
            val root = JSONObject(rawJson)
            val schema = root.optString("schema")
            if (!schema.startsWith("dafeiyu") && !schema.startsWith("prism")) {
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
                val explicitKind = v.optString("kind").trim()
                val reuse = v.optBoolean("reuseMain", false)
                val base = v.optString("baseUrl").trim()
                val key = v.optString("apiKey").trim()
                val model = v.optString("model").trim()
                val kind = when {
                    explicitKind.isNotBlank() ->
                        runCatching { VisionProviderKind.valueOf(explicitKind) }.getOrDefault(VisionProviderKind.OCR_ONLY)
                    reuse || model.contains("deepseek", true) -> VisionProviderKind.OCR_ONLY
                    base.contains("bigmodel.cn", true) || model.contains("glm", true) -> VisionProviderKind.ZHIPU_FREE
                    base.contains("siliconflow", true) -> VisionProviderKind.SILICONFLOW
                    base.isNotBlank() && key.isNotBlank() -> VisionProviderKind.CUSTOM
                    else -> VisionProviderKind.OCR_ONLY
                }
                if (kind == VisionProviderKind.OCR_ONLY) VisionConfig(kind = VisionProviderKind.OCR_ONLY)
                else VisionConfig(kind = kind, baseUrl = base, apiKey = key, model = model)
            }

            val resolve = root.optJSONObject("resolve")
            val note = root.optJSONObject("noteSync")?.let { n ->
                val mode = when (n.optString("mode").uppercase()) {
                    "OBSIDIAN" -> NoteSyncMode.OBSIDIAN
                    "FLOMO" -> NoteSyncMode.FLOMO
                    "WEBHOOK" -> NoteSyncMode.WEBHOOK
                    else -> NoteSyncMode.NONE
                }
                NoteSyncConfig(
                    mode = mode,
                    obsidianVault = n.optString("obsidianVault"),
                    obsidianFolder = n.optString("obsidianFolder", "棱镜"),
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

            val skillPrefsObj = root.optJSONObject("skillPrefs")
            val activeSkillId = skillPrefsObj?.optString("default").orEmpty().ifBlank {
                skills.firstOrNull { it.enabled }?.id.orEmpty()
            }
            val enabledSkillIds = skillPrefsObj?.optJSONArray("enabledIds")?.let { arr ->
                val set = LinkedHashSet<String>()
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) set.add(v)
                }
                if (set.isNotEmpty()) set else null
            }

            val automation = root.optJSONObject("automation")?.let { a ->
                AutomationConfig(
                    autopilotEnabled = a.optBoolean("autopilotEnabled", false),
                    autoOrbOnLaunch = a.optBoolean("autoOrbOnLaunch", true),
                    autoReadOnLaunch = a.optBoolean("autoReadOnLaunch", false),
                    autoSelectSkill = a.optBoolean("autoSelectSkill", false),
                    autoSelectRubric = a.optBoolean("autoSelectRubric", false),
                    autoFactCheck = a.optBoolean("autoFactCheck", false)
                )
            }

            val searchConfig = root.optJSONObject("search")?.let { s ->
                val kind = runCatching { SearchProviderKind.valueOf(s.optString("kind")) }
                    .getOrDefault(SearchProviderKind.NONE)
                SearchConfig(
                    kind = kind,
                    baseUrl = s.optString("baseUrl").trim(),
                    apiKey = s.optString("apiKey").trim(),
                    autoFactCheck = s.optBoolean("autoFactCheck", true)
                )
            }

            val videoConfig = root.optJSONObject("video")?.let { vc ->
                val mode = runCatching { VideoAudioMode.valueOf(vc.optString("mode")) }
                    .getOrDefault(VideoAudioMode.SUBTITLE_DEEPSEEK)
                VideoParseConfig(
                    mode = mode,
                    baseUrl = vc.optString("baseUrl").trim(),
                    apiKey = vc.optString("apiKey").trim(),
                    model = vc.optString("model").trim()
                )
            }

            val whitelist = root.optJSONObject("readWhitelist")?.let { w ->
                val map = LinkedHashMap<String, Boolean>()
                val it = w.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    map[k] = w.optBoolean(k, false)
                }
                map
            }

            val scoringObj = root.optJSONObject("scoringPlugin")
            val scoringEnabled = if (scoringObj != null && scoringObj.has("enabled")) {
                scoringObj.optBoolean("enabled", true)
            } else null
            val activeRubricId = scoringObj?.optString("activeRubricId").orEmpty().trim()
            val enabledRubricIds = scoringObj?.optJSONArray("enabledIds")?.let { arr ->
                val set = LinkedHashSet<String>()
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) set.add(v)
                }
                if (set.isNotEmpty()) set else null
            }

            val unifiedProvider = root.optJSONObject("unifiedProvider")?.let { u ->
                val kind = runCatching { UnifiedProviderKind.valueOf(u.optString("kind")) }
                    .getOrDefault(UnifiedProviderKind.NONE)
                UnifiedProviderConfig(
                    kind = kind,
                    apiKey = u.optString("apiKey").trim(),
                    textModel = u.optString("textModel").trim(),
                    visionModel = u.optString("visionModel").trim()
                )
            }
            val autoCleanImages = if (root.has("autoCleanImages")) {
                root.optBoolean("autoCleanImages", true)
            } else null

            val rubrics = ArrayList<ScoringRubric>()
            val rArr = root.optJSONArray("rubrics")
            if (rArr != null) {
                for (i in 0 until rArr.length()) {
                    val o = rArr.optJSONObject(i) ?: continue
                    RubricJson.fromJson(o)?.let { rubrics.add(it) }
                }
            }

            val orbStyle = root.optString("orbStyle").takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { OrbAppearance.valueOf(raw) }.getOrNull()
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
                    activeSkillId = activeSkillId,
                    biliCookie = resolve?.optString("biliCookie").orEmpty(),
                    automation = automation,
                    searchConfig = searchConfig,
                    videoConfig = videoConfig,
                    readWhitelist = whitelist,
                    scoringPluginEnabled = scoringEnabled,
                    activeRubricId = activeRubricId,
                    rubrics = rubrics,
                    orbStyle = orbStyle,
                    enabledSkillIds = enabledSkillIds,
                    enabledRubricIds = enabledRubricIds,
                    unifiedProvider = unifiedProvider,
                    autoCleanImages = autoCleanImages
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
