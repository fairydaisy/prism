package com.jarvis.pocket.v2.data

import android.content.Context
import com.jarvis.pocket.v2.domain.model.AutomationConfig
import com.jarvis.pocket.v2.domain.model.EffectiveVisionEndpoint
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.NoteSyncConfig
import com.jarvis.pocket.v2.domain.model.NoteSyncMode
import com.jarvis.pocket.v2.domain.model.OrbAppearance
import com.jarvis.pocket.v2.domain.model.ReadWhitelistDefaults
import com.jarvis.pocket.v2.domain.model.ScrollDepthPreset
import com.jarvis.pocket.v2.domain.model.UnifiedProviderConfig
import com.jarvis.pocket.v2.domain.model.UnifiedProviderKind
import com.jarvis.pocket.v2.domain.model.VideoAudioMode
import com.jarvis.pocket.v2.domain.model.VideoParseConfig
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchProviderKind
import com.jarvis.pocket.v2.domain.vision.CapabilityResolver
import com.jarvis.pocket.v2.domain.vision.VisionPresets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

object SettingsStore {

    private const val SP = "jarvis_v2_prefs"

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private fun bump() {
        _revision.value = System.nanoTime()
    }

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(SP, Context.MODE_PRIVATE)

    // ---------- 模型预设 ----------

    fun presets(ctx: Context): List<ModelPreset> {
        val raw = sp(ctx).getString("presets", null)
        if (raw.isNullOrBlank()) return VisionPresets.defaultModelPresets().also { savePresets(ctx, it) }
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<ModelPreset>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id").trim()
                if (id.isBlank()) continue
                list.add(
                    ModelPreset(
                        id = id,
                        name = o.optString("name", id),
                        baseUrl = o.optString("baseUrl", ""),
                        apiKey = SecretBox.unseal(ctx, o.optString("apiKey", "")),
                        model = o.optString("model", "")
                    )
                )
            }
            list.ifEmpty { VisionPresets.defaultModelPresets() }
        } catch (_: Exception) {
            VisionPresets.defaultModelPresets()
        }
    }

    fun savePresets(ctx: Context, list: List<ModelPreset>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("baseUrl", p.baseUrl.trim())
                    .put("apiKey", SecretBox.seal(ctx, p.apiKey.trim()))
                    .put("model", p.model.trim())
            )
        }
        sp(ctx).edit().putString("presets", arr.toString()).apply()
        bump()
    }

    fun currentPresetId(ctx: Context): String {
        val list = presets(ctx)
        val cur = sp(ctx).getString("preset_current", null)
        if (!cur.isNullOrBlank() && list.any { it.id == cur }) return cur
        val first = list.firstOrNull()?.id.orEmpty()
        if (first.isNotBlank()) sp(ctx).edit().putString("preset_current", first).apply()
        return first
    }

    fun setCurrentPreset(ctx: Context, id: String) {
        sp(ctx).edit().putString("preset_current", id).apply()
        bump()
    }

    fun currentPreset(ctx: Context): ModelPreset {
        val list = presets(ctx)
        val cur = currentPresetId(ctx)
        return list.firstOrNull { it.id == cur } ?: list.first()
    }

    fun upsertPreset(ctx: Context, preset: ModelPreset) {
        val list = presets(ctx).toMutableList()
        val idx = list.indexOfFirst { it.id == preset.id }
        if (idx >= 0) list[idx] = preset else list.add(preset)
        savePresets(ctx, list)
    }

    fun removePreset(ctx: Context, id: String): Boolean {
        val list = presets(ctx).toMutableList()
        if (!list.removeAll { it.id == id } || list.isEmpty()) return false
        savePresets(ctx, list)
        if (currentPresetId(ctx) == id) setCurrentPreset(ctx, list.first().id)
        return true
    }

    // ---------- 看图 / 多模态 ----------

    fun visionConfig(ctx: Context): VisionConfig {
        val p = sp(ctx)
        val kindName = p.getString("vision_kind", VisionProviderKind.OCR_ONLY.name)
        val kind = runCatching { VisionProviderKind.valueOf(kindName ?: "") }
            .getOrDefault(VisionProviderKind.OCR_ONLY)
        return VisionConfig(
            kind = kind,
            baseUrl = p.getString("vision_base", "") ?: "",
            apiKey = SecretBox.unseal(ctx, p.getString("vision_key", "") ?: ""),
            model = p.getString("vision_model", "") ?: ""
        )
    }

    fun saveVisionConfig(ctx: Context, cfg: VisionConfig) {
        sp(ctx).edit()
            .putString("vision_kind", cfg.kind.name)
            .putString("vision_base", cfg.baseUrl.trim())
            .putString("vision_key", SecretBox.seal(ctx, cfg.apiKey.trim()))
            .putString("vision_model", cfg.model.trim())
            .apply()
        bump()
    }

    // ---------- 统一国内免 VPN 模型托管 ----------

    fun unifiedProvider(ctx: Context): UnifiedProviderConfig {
        val p = sp(ctx)
        val kindName = p.getString("unified_kind", UnifiedProviderKind.NONE.name)
        val kind = runCatching { UnifiedProviderKind.valueOf(kindName ?: "") }
            .getOrDefault(UnifiedProviderKind.NONE)
        return UnifiedProviderConfig(
            kind = kind,
            apiKey = SecretBox.unseal(ctx, p.getString("unified_key", "") ?: ""),
            textModel = p.getString("unified_text_model", "") ?: "",
            visionModel = p.getString("unified_vision_model", "") ?: ""
        )
    }

    fun saveUnifiedProvider(ctx: Context, cfg: UnifiedProviderConfig) {
        sp(ctx).edit()
            .putString("unified_kind", cfg.kind.name)
            .putString("unified_key", SecretBox.seal(ctx, cfg.apiKey.trim()))
            .putString("unified_text_model", cfg.textModel.trim())
            .putString("unified_vision_model", cfg.visionModel.trim())
            .apply()
        bump()
    }

    fun effectivePreset(ctx: Context): ModelPreset =
        CapabilityResolver.resolveMainPreset(unifiedProvider(ctx), currentPreset(ctx))

    fun effectiveVision(ctx: Context): EffectiveVisionEndpoint? =
        CapabilityResolver.resolveVision(unifiedProvider(ctx), visionConfig(ctx), presets(ctx), currentPreset(ctx))

    fun effectiveSearchConfig(ctx: Context): SearchConfig =
        CapabilityResolver.resolveSearch(unifiedProvider(ctx), searchConfig(ctx))

    fun effectiveVideoConfig(ctx: Context): VideoParseConfig =
        CapabilityResolver.resolveVideo(unifiedProvider(ctx), videoConfig(ctx))

    // ---------- 多选启用集合（智能匹配候选池） ----------

    fun enabledSkillIds(ctx: Context, allIds: Collection<String>): Set<String> {
        val core7 = allIds.filter { it in SkillStore.CORE_SKILL_IDS }.toSet()
        val fallback = core7.ifEmpty { allIds.toSet() }
        val raw = sp(ctx).getString("enabled_skill_ids_json", null)
        if (raw.isNullOrBlank()) return fallback
        return try {
            val arr = JSONArray(raw)
            val parsed = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optString(i).trim()
                if (id.isNotBlank() && id in allIds) parsed.add(id)
            }
            if (parsed.isEmpty()) fallback else parsed
        } catch (_: Exception) {
            fallback
        }
    }

    fun setEnabledSkillIds(ctx: Context, ids: Set<String>) {
        sp(ctx).edit().putString("enabled_skill_ids_json", JSONArray(ids.toList()).toString()).apply()
        bump()
    }

    fun enabledRubricIds(ctx: Context, allIds: Collection<String>): Set<String> {
        val raw = sp(ctx).getString("enabled_rubric_ids_json", null)
        if (raw.isNullOrBlank()) return allIds.toSet()
        return try {
            val arr = JSONArray(raw)
            val parsed = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optString(i).trim()
                if (id.isNotBlank() && id in allIds) parsed.add(id)
            }
            if (parsed.isEmpty()) allIds.toSet() else parsed
        } catch (_: Exception) {
            allIds.toSet()
        }
    }

    fun setEnabledRubricIds(ctx: Context, ids: Set<String>) {
        sp(ctx).edit().putString("enabled_rubric_ids_json", JSONArray(ids.toList()).toString()).apply()
        bump()
    }

    // ---------- 解析后自动清理本地图片缓存 ----------

    fun isAutoCleanImages(ctx: Context): Boolean = sp(ctx).getBoolean("auto_clean_images", true)

    fun setAutoCleanImages(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("auto_clean_images", enabled).apply()
        bump()
    }

    // ---------- 自动滚屏深度上限 ----------

    fun scrollDepth(ctx: Context): ScrollDepthPreset {
        val raw = sp(ctx).getString("scroll_depth_preset", ScrollDepthPreset.STANDARD.name)
        return runCatching { ScrollDepthPreset.valueOf(raw ?: "") }.getOrDefault(ScrollDepthPreset.STANDARD)
    }

    fun setScrollDepth(ctx: Context, preset: ScrollDepthPreset) {
        sp(ctx).edit().putString("scroll_depth_preset", preset.name).apply()
        bump()
    }

    // ---------- 视频多模态 / 音频转写配置 ----------

    fun videoConfig(ctx: Context): VideoParseConfig {
        val p = sp(ctx)
        val modeName = p.getString("video_mode", VideoAudioMode.SUBTITLE_DEEPSEEK.name)
        val mode = runCatching { VideoAudioMode.valueOf(modeName ?: "") }
            .getOrDefault(VideoAudioMode.SUBTITLE_DEEPSEEK)
        return VideoParseConfig(
            mode = mode,
            baseUrl = p.getString("video_base", "") ?: "",
            apiKey = SecretBox.unseal(ctx, p.getString("video_key", "") ?: ""),
            model = p.getString("video_model", "") ?: ""
        )
    }

    fun saveVideoConfig(ctx: Context, cfg: VideoParseConfig) {
        sp(ctx).edit()
            .putString("video_mode", cfg.mode.name)
            .putString("video_base", cfg.baseUrl.trim())
            .putString("video_key", SecretBox.seal(ctx, cfg.apiKey.trim()))
            .putString("video_model", cfg.model.trim())
            .apply()
        bump()
    }

    // ---------- 悬浮球 & 读屏 & 站点解析 ----------

    fun orbAppearance(ctx: Context): OrbAppearance {
        val name = sp(ctx).getString("orb_style", OrbAppearance.MINIMAL_ORB.name)
        return runCatching { OrbAppearance.valueOf(name ?: "") }.getOrDefault(OrbAppearance.MINIMAL_ORB)
    }

    fun setOrbAppearance(ctx: Context, style: OrbAppearance) {
        sp(ctx).edit().putString("orb_style", style.name).apply()
        bump()
    }

    fun isOrbDismissed(ctx: Context): Boolean = sp(ctx).getBoolean("orb_dismissed", false)

    fun setOrbDismissed(ctx: Context, dismissed: Boolean) {
        sp(ctx).edit().putBoolean("orb_dismissed", dismissed).apply()
        bump()
    }

    fun isAutoReadEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("auto_read", false)

    fun setAutoReadEnabled(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("auto_read", enabled).apply()
        bump()
    }

    fun parseEndpoint(ctx: Context): String = sp(ctx).getString("parse_endpoint", "") ?: ""

    fun setParseEndpoint(ctx: Context, url: String) {
        sp(ctx).edit().putString("parse_endpoint", url.trim()).apply()
        bump()
    }

    fun zhihuCookie(ctx: Context): String =
        SecretBox.unseal(ctx, sp(ctx).getString("zhihu_cookie", "") ?: "")

    fun setZhihuCookie(ctx: Context, cookie: String) {
        sp(ctx).edit().putString("zhihu_cookie", SecretBox.seal(ctx, cookie.trim())).apply()
        bump()
    }

    fun xhsCookie(ctx: Context): String =
        SecretBox.unseal(ctx, sp(ctx).getString("xhs_cookie", "") ?: "")

    fun setXhsCookie(ctx: Context, cookie: String) {
        sp(ctx).edit().putString("xhs_cookie", SecretBox.seal(ctx, cookie.trim())).apply()
        bump()
    }

    fun biliCookie(ctx: Context): String =
        SecretBox.unseal(ctx, sp(ctx).getString("bili_cookie", "") ?: "")

    fun setBiliCookie(ctx: Context, cookie: String) {
        sp(ctx).edit().putString("bili_cookie", SecretBox.seal(ctx, cookie.trim())).apply()
        bump()
    }

    fun cookieFor(ctx: Context, url: String): String {
        val u = url.lowercase()
        return when {
            u.contains("zhihu") -> zhihuCookie(ctx)
            u.contains("xiaohongshu") || u.contains("xhslink") -> xhsCookie(ctx)
            u.contains("bilibili") || u.contains("b23.tv") -> biliCookie(ctx)
            else -> ""
        }
    }

    // ---------- 自动化 & 无人驾驶预设 ----------

    fun ensureV26DefaultsMigrated(ctx: Context) {
        val p = sp(ctx)
        if (p.getBoolean("migrated_v2_6_defaults", false)) return
        p.edit()
            .putBoolean("auto_pilot", true)
            .putBoolean("auto_orb_on_launch", true)
            .putBoolean("auto_read_on_launch", true)
            .putBoolean("auto_select_skill", true)
            .putBoolean("auto_select_rubric", true)
            .putBoolean("auto_fact_check", true)
            .putBoolean("auto_read", false)
            .putBoolean("scoring_plugin_enabled", true)
            .putBoolean("migrated_v2_6_defaults", true)
            .apply()
        bump()
    }

    fun automation(ctx: Context): AutomationConfig {
        ensureV26DefaultsMigrated(ctx)
        val p = sp(ctx)
        return AutomationConfig(
            autopilotEnabled = p.getBoolean("auto_pilot", true),
            autoOrbOnLaunch = p.getBoolean("auto_orb_on_launch", true),
            autoReadOnLaunch = p.getBoolean("auto_read_on_launch", true),
            autoSelectSkill = p.getBoolean("auto_select_skill", true),
            autoSelectRubric = p.getBoolean("auto_select_rubric", true),
            autoFactCheck = p.getBoolean("auto_fact_check", true)
        )
    }

    fun saveAutomation(ctx: Context, cfg: AutomationConfig) {
        sp(ctx).edit()
            .putBoolean("auto_pilot", cfg.autopilotEnabled)
            .putBoolean("auto_orb_on_launch", cfg.autoOrbOnLaunch)
            .putBoolean("auto_read_on_launch", cfg.autoReadOnLaunch)
            .putBoolean("auto_select_skill", cfg.autoSelectSkill)
            .putBoolean("auto_select_rubric", cfg.autoSelectRubric)
            .putBoolean("auto_fact_check", cfg.autoFactCheck)
            .apply()
        bump()
    }

    fun applyAutopilot(ctx: Context, enable: Boolean) {
        if (enable) {
            saveAutomation(
                ctx,
                AutomationConfig(
                    autopilotEnabled = true,
                    autoOrbOnLaunch = true,
                    autoReadOnLaunch = true,
                    autoSelectSkill = true,
                    autoSelectRubric = true,
                    autoFactCheck = true
                )
            )
            // 无人驾驶解耦「切入应用自动读」：开启无障碍通道供悬浮球点按，不强制自动抓读
            setAutoReadEnabled(ctx, false)
            setOrbDismissed(ctx, false)
            RubricStore.setPluginEnabled(ctx, true)
            val ns = noteSync(ctx)
            if (ns.isReady && !ns.autoHigh) {
                saveNoteSync(ctx, ns.copy(autoHigh = true))
            }
        } else {
            val cur = automation(ctx)
            saveAutomation(
                ctx,
                cur.copy(
                    autopilotEnabled = false,
                    autoReadOnLaunch = false,
                    autoSelectSkill = false,
                    autoSelectRubric = false,
                    autoFactCheck = false
                )
            )
            setAutoReadEnabled(ctx, false)
        }
    }

    // ---------- 联网事实核查搜索源 ----------

    fun searchConfig(ctx: Context): SearchConfig {
        val p = sp(ctx)
        val kindName = p.getString("search_kind", SearchProviderKind.NONE.name)
        val kind = runCatching { SearchProviderKind.valueOf(kindName ?: "") }
            .getOrDefault(SearchProviderKind.NONE)
        return SearchConfig(
            kind = kind,
            baseUrl = p.getString("search_base_url", "") ?: "",
            apiKey = SecretBox.unseal(ctx, p.getString("search_api_key", "") ?: ""),
            autoFactCheck = p.getBoolean("search_auto_fact_check", true)
        )
    }

    fun saveSearchConfig(ctx: Context, cfg: SearchConfig) {
        sp(ctx).edit()
            .putString("search_kind", cfg.kind.name)
            .putString("search_base_url", cfg.baseUrl.trim())
            .putString("search_api_key", SecretBox.seal(ctx, cfg.apiKey.trim()))
            .putBoolean("search_auto_fact_check", cfg.autoFactCheck)
            .apply()
        bump()
    }

    // ---------- 自动读屏白名单 ----------

    fun readWhitelist(ctx: Context): Map<String, Boolean> {
        val p = sp(ctx)
        val defaults = ReadWhitelistDefaults.defaultEnabledMap()
        val raw = p.getString("read_whitelist_json", null) ?: return defaults
        return try {
            val obj = JSONObject(raw)
            defaults.mapValues { (pkg, def) ->
                if (obj.has(pkg)) obj.optBoolean(pkg, def) else def
            }
        } catch (_: Exception) {
            defaults
        }
    }

    fun setReadWhitelistApp(ctx: Context, pkg: String, enabled: Boolean) {
        val norm = ReadWhitelistDefaults.normalizePkg(pkg)
        val map = readWhitelist(ctx).toMutableMap()
        map[norm] = enabled
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        sp(ctx).edit().putString("read_whitelist_json", obj.toString()).apply()
        bump()
    }

    fun isPackageWhitelisted(ctx: Context, pkg: String): Boolean {
        val norm = ReadWhitelistDefaults.normalizePkg(pkg)
        return readWhitelist(ctx)[norm] == true
    }

    // ---------- 笔记同步 ----------

    fun noteSync(ctx: Context): NoteSyncConfig {
        val p = sp(ctx)
        val mode = runCatching {
            NoteSyncMode.valueOf(p.getString("note_mode", NoteSyncMode.NONE.name) ?: NoteSyncMode.NONE.name)
        }.getOrDefault(NoteSyncMode.NONE)
        return NoteSyncConfig(
            mode = mode,
            obsidianVault = p.getString("note_obs_vault", "") ?: "",
            obsidianFolder = p.getString("note_obs_folder", "棱镜") ?: "棱镜",
            flomoUrl = SecretBox.unseal(ctx, p.getString("note_flomo_url", "") ?: ""),
            webhookUrl = p.getString("note_wh_url", "") ?: "",
            webhookToken = SecretBox.unseal(ctx, p.getString("note_wh_token", "") ?: ""),
            autoHigh = p.getBoolean("note_auto_high", false)
        )
    }

    fun saveNoteSync(ctx: Context, cfg: NoteSyncConfig) {
        sp(ctx).edit()
            .putString("note_mode", cfg.mode.name)
            .putString("note_obs_vault", cfg.obsidianVault.trim())
            .putString("note_obs_folder", cfg.obsidianFolder.trim())
            .putString("note_flomo_url", SecretBox.seal(ctx, cfg.flomoUrl.trim()))
            .putString("note_wh_url", cfg.webhookUrl.trim())
            .putString("note_wh_token", SecretBox.seal(ctx, cfg.webhookToken.trim()))
            .putBoolean("note_auto_high", cfg.autoHigh)
            .apply()
        bump()
    }

    fun activeSkillId(ctx: Context): String = sp(ctx).getString("active_skill", "") ?: ""

    fun setActiveSkillId(ctx: Context, id: String) {
        sp(ctx).edit().putString("active_skill", id).apply()
        bump()
    }

    fun galleryUrl(ctx: Context): String = sp(ctx).getString("gallery_url", "") ?: ""

    fun setGalleryUrl(ctx: Context, url: String) {
        sp(ctx).edit().putString("gallery_url", url.trim()).apply()
        bump()
    }
}
