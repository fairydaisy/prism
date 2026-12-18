package com.jarvis.pocket.v2.data

import android.content.Context
import com.jarvis.pocket.v2.domain.model.EffectiveVisionEndpoint
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.NoteSyncConfig
import com.jarvis.pocket.v2.domain.model.NoteSyncMode
import com.jarvis.pocket.v2.domain.model.OrbAppearance
import com.jarvis.pocket.v2.domain.model.VisionConfig
import com.jarvis.pocket.v2.domain.model.VisionProviderKind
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
        val kindName = p.getString("vision_kind", VisionProviderKind.DEEPSEEK_REUSE.name)
        val kind = runCatching { VisionProviderKind.valueOf(kindName ?: "") }
            .getOrDefault(VisionProviderKind.DEEPSEEK_REUSE)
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

    fun effectiveVision(ctx: Context): EffectiveVisionEndpoint? =
        VisionPresets.resolve(visionConfig(ctx), presets(ctx), currentPreset(ctx))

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

    fun cookieFor(ctx: Context, url: String): String {
        val u = url.lowercase()
        return when {
            u.contains("zhihu") -> zhihuCookie(ctx)
            u.contains("xiaohongshu") || u.contains("xhslink") -> xhsCookie(ctx)
            else -> ""
        }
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
            obsidianFolder = p.getString("note_obs_folder", "大肥鱼") ?: "大肥鱼",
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
