package com.jarvis.pocket.v2.domain.pipeline

import com.jarvis.pocket.v2.domain.dedupe.DedupeCandidate
import com.jarvis.pocket.v2.domain.dedupe.DedupeEngine
import com.jarvis.pocket.v2.domain.model.ArchiveItem
import com.jarvis.pocket.v2.domain.model.AutomationConfig
import com.jarvis.pocket.v2.domain.model.EffectiveVisionEndpoint
import com.jarvis.pocket.v2.domain.model.LlmUsage
import com.jarvis.pocket.v2.domain.model.ModelPreset
import com.jarvis.pocket.v2.domain.model.Skill
import com.jarvis.pocket.v2.domain.net.CancelToken
import com.jarvis.pocket.v2.domain.net.ParsedPage
import com.jarvis.pocket.v2.domain.scoring.RubricPresets
import com.jarvis.pocket.v2.domain.scoring.ScoringPluginState
import com.jarvis.pocket.v2.domain.scoring.ScoringRubric
import com.jarvis.pocket.v2.domain.scoring.TierTone
import com.jarvis.pocket.v2.domain.verify.SearchConfig
import com.jarvis.pocket.v2.domain.verify.SearchEvidence
import com.jarvis.pocket.v2.domain.verify.SearchProviderKind
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisPipelineTest {

    private open class FakePorts(
        var scoringEnabled: Boolean = true,
        var visionEndpoint: EffectiveVisionEndpoint? = null,
        var ocrResult: String = "",
        var chatResponse: String = """{"oneLine":"总结到位","scores":{"I":82,"L":80,"U":78,"E":75},"flags":[],"sections":{"核心观点":"论述清晰"}}""",
        var visionResponse: String = """{"oneLine":"看图解析成功","extractedText":"图里是关于认知偏误的讨论。","scores":{"I":75,"L":74,"U":70,"E":68},"flags":[],"sections":{"要点":"图表清晰"}}""",
        var automation: AutomationConfig = AutomationConfig(),
        var searchCfg: SearchConfig = SearchConfig(),
        var searchResults: List<SearchEvidence> = emptyList(),
        var routerResponse: String = "",
        var extraSkills: List<Skill> = emptyList(),
        var customRubrics: List<ScoringRubric>? = null,
        var autoCleanImages: Boolean = false
    ) : PipelinePorts {
        var nextId = 1L
        val items = LinkedHashMap<Long, ArchiveItem>()
        val latestCards = HashMap<Long, JSONObject>()
        var lastSystemPrompt = ""
        var lastRouterSystemPrompt = ""
        var lastTemperature = -1.0
        var lastUpdatedTitle = ""
        var chatCalls = 0
        var routerCalls = 0
        var visionCalls = 0
        var searchCalls = 0
        var favMarkedIds = ArrayList<Long>()
        var cleanedMediaCalls = ArrayList<Pair<Long, List<String>>>()

        override fun loadSkills() = listOf(
            Skill(
                id = "analyze_universal",
                name = "通用深度解析",
                desc = "四模式",
                enabled = true,
                systemPrompt = "你是一个客观的内容分析师。",
                allowScoring = true
            )
        ) + extraSkills
        override fun activeSkillId() = "analyze_universal"
        override fun currentPreset() = ModelPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "sk-test", "deepseek-chat")
        override fun effectiveVision() = visionEndpoint
        override fun scoringPluginState() = ScoringPluginState(scoringEnabled, RubricPresets.ID_DAILY_BALANCED)
        override fun activeRubric(): ScoringRubric = (customRubrics ?: RubricPresets.all()).first()
        override fun loadRubrics(): List<ScoringRubric> = customRubrics ?: RubricPresets.all()
        override fun automationConfig(): AutomationConfig = automation
        override fun searchConfig(): SearchConfig = searchCfg
        override fun searchWeb(query: String, config: SearchConfig): List<SearchEvidence> {
            searchCalls++
            return searchResults
        }
        override fun ocrImages(mediaPaths: List<String>) = ocrResult
        override fun resolveLink(url: String) = ParsedPage("", "", "", false, "mock", url)
        override fun recentCandidates(sinceMs: Long) = items.values.map {
            DedupeCandidate(it.id, it.canonicalUrl, it.contentHash, it.title, it.latestOneLine, it.createdAt, it.cleanText.take(600))
        }
        override fun findItem(itemId: Long) = items[itemId]
        override fun latestCard(itemId: Long) = latestCards[itemId]
        val analysisCards = HashMap<Long, JSONObject>()
        override fun findAnalysisCard(analysisId: Long): JSONObject? = analysisCards[analysisId]
        override fun updateAnalysisCard(analysisId: Long, cardJson: String) {
            analysisCards[analysisId] = JSONObject(cardJson)
        }
        override fun saveItem(
            appName: String, title: String, url: String, canonicalUrl: String,
            cleanText: String, rawText: String, contentHash: String, source: String,
            mediaPaths: List<String>, author: String
        ): Long {
            val id = nextId++
            items[id] = ArchiveItem(
                id = id, appName = appName, title = title, url = url, canonicalUrl = canonicalUrl,
                cleanText = cleanText, rawText = rawText, contentHash = contentHash,
                source = source, mediaPaths = mediaPaths, author = author, createdAt = nowMs()
            )
            return id
        }
        override fun updateFormattedText(itemId: Long, formattedText: String) {
            items[itemId]?.let { items[itemId] = it.copy(formattedText = formattedText) }
        }
        override fun updateTitle(itemId: Long, title: String) {
            lastUpdatedTitle = title
            items[itemId]?.let { items[itemId] = it.copy(title = title) }
        }
        override fun saveAnalysis(
            itemId: Long, skillId: String, rubricId: String, total: Int, grade: String,
            tierTone: TierTone, dimensionScoresJson: String, flagsJson: String, cardJson: String, model: String
        ) {
            val obj = JSONObject(cardJson)
            latestCards[itemId] = obj
            items[itemId]?.let {
                items[itemId] = it.copy(latestOneLine = obj.optString("oneLine"), latestTotal = total, latestGrade = grade)
            }
        }
        override fun chat(
            baseUrl: String, apiKey: String, model: String, system: String,
            user: String, maxTokens: Int, temperature: Double, cancelToken: CancelToken?
        ): String {
            if (system.contains("超轻量内容分类器")) {
                routerCalls++
                lastRouterSystemPrompt = system
                if (routerResponse.isNotBlank()) return routerResponse
            }
            chatCalls++
            lastSystemPrompt = system
            lastTemperature = temperature
            return chatResponse
        }
        override fun chatVision(
            baseUrl: String, apiKey: String, model: String, system: String,
            user: String, mediaPaths: List<String>, maxTokens: Int, temperature: Double, cancelToken: CancelToken?
        ): String {
            visionCalls++
            lastSystemPrompt = system
            return visionResponse
        }
        override fun onExcellentSaved(itemId: Long) {}
        override fun markFavorite(itemId: Long) {
            favMarkedIds.add(itemId)
        }
        override fun autoCleanImagesAfterAnalyze(): Boolean = autoCleanImages
        override fun onImagesAnalyzedClean(itemId: Long, mediaPaths: List<String>) {
            cleanedMediaCalls.add(itemId to mediaPaths)
        }
        override fun consumeLastUsage(): LlmUsage = LlmUsage(promptTokens = 120, completionTokens = 80, totalTokens = 200)
        override fun log(msg: String) {}
        override fun nowMs() = 1_700_000_000_000L
    }

    @Test
    fun disablingScoringPluginOmitsScoresAndFlagsCompletely() {
        val ports = FakePorts(
            scoringEnabled = false,
            chatResponse = """{"oneLine":"纯提炼总结","sections":{"本质":"无评分模式输出"}}"""
        )
        val pipe = AnalysisPipeline(ports)
        val body = "这是一篇讨论技术架构演进的深度文章，包含完整的工程案例和取舍分析，没有水分。".repeat(2)
        val res = pipe.analyze("知乎", "架构复盘", "https://www.zhihu.com/p/123", body, "share")

        assertFalse(res.isLocalFallback)
        assertEquals(-1, res.total)
        assertEquals("", res.grade)
        assertTrue(res.flags.isEmpty())
        assertFalse("关闭评分插件时不注入 Rubric Prompt", ports.lastSystemPrompt.contains("附加评分模块"))
    }

    @Test
    fun visionModelRunsDirectlyOnImagesAndFallsBackToOcrOnFailure() {
        val ports = FakePorts(
            visionEndpoint = EffectiveVisionEndpoint("https://api.deepseek.com/v1", "sk-ds", "deepseek-flash")
        )
        val pipe = AnalysisPipeline(ports)
        val res = pipe.analyze("相册", "", "", "", "image", mediaPaths = listOf("/tmp/a.jpg"))
        assertEquals(1, ports.visionCalls)
        assertEquals(0, ports.chatCalls)
        assertEquals("看图解析成功", res.oneLine)
        // 75/74/70/68 => 校准后 81/80/77/75 => 加权约 79
        assertEquals(79, res.total)

        // 若看图返回非法内容，会自动 JSON 重试一次（共 3 次视觉调用）后再降级到本地 OCR + 文本分析
        ports.visionResponse = "invalid json"
        ports.ocrResult = "这是从长截图里识别出来的完整文字内容，长度足够触发一次正规认知解析流程，不含噪声。".repeat(2)
        val fallback = pipe.analyze("相册", "", "", "", "image", mediaPaths = listOf("/tmp/b.jpg"))
        assertEquals(3, ports.visionCalls)
        assertEquals(1, ports.chatCalls)
        assertEquals("总结到位", fallback.oneLine)
    }

    @Test
    fun formatRawTextWithAiPersistsFormattedMarkdown() {
        val ports = FakePorts()
        val id = ports.saveItem("知乎", "标题", "", "", "断行\n文本内容测试", "断行\n文本内容测试", DedupeEngine.fingerprint("断行"), "v2", emptyList(), "")
        ports.chatResponse = """{"formatted":"这是整理后的完整自然段文本。"}"""
        val res = AnalysisPipeline(ports).formatRawTextWithAi(id)
        assertTrue(res.isSuccess)
        assertEquals("这是整理后的完整自然段文本。", ports.findItem(id)?.formattedText)
    }

    @Test
    fun preferVisionUsesVisionEvenWhenOcrTextExistsAndFallsBackOnError() {
        val ports = FakePorts(
            visionEndpoint = EffectiveVisionEndpoint("https://api.deepseek.com/v1", "sk-ds", "deepseek-flash")
        )
        val pipe = AnalysisPipeline(ports)
        val ocrSample = "这是一段带了少量识别错字的 OCR 文本，用来模拟小红书连拍抓屏的本地识别输出。".repeat(2)
        val res1 = pipe.analyze("小红书", "", "", ocrSample, "a11y", mediaPaths = listOf("/tmp/xhs1.jpg"), preferVision = true)
        assertEquals(1, ports.visionCalls)
        assertEquals(0, ports.chatCalls)
        assertEquals("看图解析成功", res1.oneLine)

        // 若看图接口返回非 JSON 文本，会重试 1 次（共 3 次视觉调用）后自动退回已有 ocrSample 走文本分析
        ports.visionResponse = "HTTP 404 model not found"
        val res2 = pipe.analyze("小红书", "", "", ocrSample, "a11y", mediaPaths = listOf("/tmp/xhs2.jpg"), skipDedupe = true, preferVision = true)
        assertEquals(3, ports.visionCalls)
        assertEquals(1, ports.chatCalls)
        assertEquals("总结到位", res2.oneLine)
    }

    @Test
    fun visionNearDuplicateSkipsSecondVisionCall() {
        val ports = FakePorts(
            visionEndpoint = EffectiveVisionEndpoint("https://api.deepseek.com/v1", "sk-ds", "deepseek-flash")
        )
        val pipe = AnalysisPipeline(ports)
        val ocr1 = "尊界V800发布后引发广泛讨论，从底盘架构到座舱交互体验都做了大幅升级，同时售价与交付周期成为车主关注焦点，本文拆解核心参数与真实竞争格局。"
        val ocr2 = "尊界V800发布后引发广泛讨论，从底盘架构到座舱交互体验都做了大幅升级，同时售价与交付周期成为车主关注焦点，本文拆解核心参数与竞争格局！"
        val first = pipe.analyze("小红书", "", "", ocr1, "a11y", mediaPaths = listOf("/tmp/x1.jpg"), preferVision = true)
        assertFalse(first.reusedFromDedupe)
        assertEquals(1, ports.visionCalls)

        val second = pipe.analyze("小红书", "", "", ocr2, "a11y", mediaPaths = listOf("/tmp/x2.jpg"), preferVision = true)
        assertTrue(second.reusedFromDedupe)
        assertEquals(first.itemId, second.itemId)
        assertEquals(1, ports.visionCalls)
    }

    @Test
    fun dynamicRoutingCustomSkillTitleBackfillTempZeroAndOfflineFactCheck() {
        val customSkill = Skill("custom_book", "书评拆解", desc = "拆解书籍与长篇方法论", enabled = true, systemPrompt = "你是书评人。", temperature = 0.7)
        val ports = FakePorts(
            scoringEnabled = true,
            automation = AutomationConfig(
                autopilotEnabled = true,
                autoSelectSkill = true,
                autoSelectRubric = true,
                autoFactCheck = true
            ),
            searchCfg = SearchConfig(SearchProviderKind.NONE, "", "", autoFactCheck = true),
            routerResponse = """{"category":"science_explainer","skillId":"custom_book","rubricId":"daily_balanced","reason":"科学书籍拆解","claims":["多巴胺只决定渴望"]}""",
            extraSkills = listOf(customSkill),
            chatResponse = """{"title":"多巴胺渴望机制的科学边界","oneLine":"区分欲望与快乐","scores":{"I":80,"L":78,"U":76,"E":74},"flags":[],"sections":{"待核查清单":"高可验证性"}}"""
        )
        val body = "神经科学书籍中指出多巴胺主要编码奖励预测误差和渴望动机，而不是单纯产生快乐体验，这一机制在大量实验中得到讨论。".repeat(2)
        val res = AnalysisPipeline(ports).analyze("知乎", "", "https://www.zhihu.com/p/777", body, "share")

        assertEquals("custom_book", res.skillId)
        assertEquals(0.0, ports.lastTemperature, 0.0001)
        assertEquals("多巴胺渴望机制的科学边界", ports.lastUpdatedTitle)
        assertEquals(0, ports.searchCalls)
        assertTrue(ports.lastSystemPrompt.contains("常识与科学共识体检"))
        assertTrue(ports.lastSystemPrompt.contains("严禁声称「已联网核查」"))
    }

    @Test
    fun autopilotRoutesScienceSkillRubricAndInjectsWebEvidence() {
        val ports = FakePorts(
            scoringEnabled = true,
            automation = AutomationConfig(
                autopilotEnabled = true,
                autoSelectSkill = true,
                autoSelectRubric = true,
                autoFactCheck = true
            ),
            searchCfg = SearchConfig(SearchProviderKind.TAVILY, "", "tvly-test", autoFactCheck = true),
            searchResults = listOf(SearchEvidence("权威综述", "https://nih.gov/sleep", "睡眠巩固海马体记忆")),
            routerResponse = """{"category":"science_explainer","reason":"心理学机制","claims":["睡眠巩固记忆"]}""",
            extraSkills = listOf(Skill("science_factcheck", "科普核查专员", enabled = true, systemPrompt = "你是科普核查员。")),
            chatResponse = """{"oneLine":"机制基本成立","scores":{"F":85,"M":82,"C":80,"R":78},"flags":[],"sections":{"核查结论":"与NIH资料一致"}}"""
        )
        val body = "心理学研究表明深度睡眠有助于海马体巩固长期记忆，相关神经机制已被多次实验验证。".repeat(3)
        val res = AnalysisPipeline(ports).analyze("知乎", "睡眠与记忆", "https://www.zhihu.com/p/999", body, "share")

        assertEquals("science_factcheck", res.skillId)
        assertEquals("科普核查", res.routedCategory)
        assertEquals("科普严谨度审查", res.rubricName)
        assertEquals(1, ports.searchCalls)
        assertTrue(ports.lastSystemPrompt.contains("https://nih.gov/sleep"))
        assertEquals(1, res.card.optJSONArray("verifySources")?.length())
    }

    @Test
    fun scoringOffSuppressesAutoRubricEvenWhenAutopilotIsOn() {
        val ports = FakePorts(
            scoringEnabled = false,
            automation = AutomationConfig(
                autopilotEnabled = true,
                autoSelectSkill = true,
                autoSelectRubric = true,
                autoFactCheck = false
            ),
            routerResponse = """{"category":"science_explainer","reason":"科普","claims":[]}""",
            extraSkills = listOf(Skill("science_factcheck", "科普核查专员", enabled = true, systemPrompt = "你是科普核查员。")),
            chatResponse = """{"oneLine":"纯科普解读","sections":{"核心机制":"解释清晰"}}"""
        )
        val body = "心理学研究表明深度睡眠有助于海马体巩固长期记忆，相关神经机制已被多次实验验证。".repeat(3)
        val res = AnalysisPipeline(ports).analyze("知乎", "睡眠", "https://www.zhihu.com/p/888", body, "share")

        assertEquals("science_factcheck", res.skillId)
        assertEquals(-1, res.total)
        assertEquals("", res.rubricName)
        assertFalse(ports.lastSystemPrompt.contains("附加评分模块"))
    }

    @Test
    fun visionPipelineRunsFactCheckRetriesInvalidJsonAndRecordsUsage() {
        var attempt = 0
        val ports = object : FakePorts(
            visionEndpoint = EffectiveVisionEndpoint("https://open.bigmodel.cn/api/paas/v4", "zp-key", "glm-4v-flash"),
            automation = AutomationConfig(
                autopilotEnabled = true,
                autoSelectSkill = true,
                autoSelectRubric = true,
                autoFactCheck = true
            ),
            searchCfg = SearchConfig(SearchProviderKind.TAVILY, "", "tvly-test", autoFactCheck = true),
            searchResults = listOf(SearchEvidence("权威科普", "https://example.org/science", "实验综述结论")),
            routerResponse = """{"category":"science_explainer","reason":"医学科普","claims":["维生素C防感冒"]}""",
            extraSkills = listOf(Skill("science_factcheck", "科普核查专员", enabled = true, systemPrompt = "你是科普核查员。"))
        ) {
            override fun chatVision(
                baseUrl: String, apiKey: String, model: String, system: String,
                user: String, mediaPaths: List<String>, maxTokens: Int, temperature: Double, cancelToken: CancelToken?
            ): String {
                visionCalls++
                lastSystemPrompt = system
                attempt++
                return if (attempt == 1) "not valid json"
                else """{"title":"维C防感冒的证据边界","oneLine":"日常预防效果有限","scores":{"F":80,"M":78,"C":76,"R":75},"flags":[],"sections":{"核查":"证据不足"}}"""
            }
        }
        val ocr = "研究表明普通人群日常大剂量补充维生素C并不能显著降低感冒发生率，但在极端寒冷运动场景下可能缩短病程。".repeat(2)
        val res = AnalysisPipeline(ports).analyze("小红书", "", "", ocr, "a11y", mediaPaths = listOf("/tmp/s1.jpg"), preferVision = true)
        assertEquals(2, ports.visionCalls)
        assertEquals(1, ports.searchCalls)
        assertTrue(ports.lastSystemPrompt.contains("https://example.org/science"))
        // 1 次路由分类 + 1 次失败看图 + 1 次重试看图 = 3 * 200 tokens
        assertEquals(600, res.card.optJSONObject("meta")?.optInt("totalTokens"))
    }

    @Test
    fun a11yTruncatedTitleIsOverwrittenByAiBackfill() {
        val ports = FakePorts(
            chatResponse = """{"title":"为什么睡眠不足会导致判断力下降","oneLine":"核心结论","scores":{"I":80,"L":80,"U":80,"E":80},"flags":[],"sections":{"核心":"论述清晰"}}"""
        )
        val body = "研究表明连续一周每晚睡眠少于六小时会削弱前额叶皮层的执行功能与情绪抑制能力，使决策风险偏好明显升高。".repeat(2)
        AnalysisPipeline(ports).analyze("知乎", "为什么睡眠不足会…", "https://www.zhihu.com/question/12345", body, "a11y")
        assertEquals("为什么睡眠不足会导致判断力下降", ports.lastUpdatedTitle)
    }

    @Test
    fun smartRoutingOnlyConsidersEnabledSubsetOfSkillsAndRubrics() {
        val enabledCustom = Skill("sk_on", "深度精读", desc = "已启用", enabled = true, systemPrompt = "精读")
        val disabledCustom = Skill("sk_off", "爆款拆解", desc = "未启用", enabled = false, systemPrompt = "爆款")
        val rbOn = RubricPresets.all().first().copy(enabled = true)
        val rbOff = RubricPresets.all().last().copy(enabled = false)
        val ports = FakePorts(
            automation = AutomationConfig(autoSelectSkill = true, autoSelectRubric = true),
            extraSkills = listOf(enabledCustom, disabledCustom),
            customRubrics = listOf(rbOn, rbOff),
            routerResponse = """{"category":"daily_opinion","skillId":"sk_off","rubricId":"${rbOff.id}","reason":"测试"}"""
        )
        val body = "这是一篇测试候选池范围的长文章，里面包含足够多的文字来触发完整分析管线与智能路由。".repeat(2)
        val res = AnalysisPipeline(ports).analyze("知乎", "测试", "https://www.zhihu.com/p/555", body, "share")
        // 路由菜单不得包含未启用技能；且即使模型返回了未启用技能 ID 也必须被候选池拦截
        assertFalse(ports.lastRouterSystemPrompt.contains("sk_off"))
        assertTrue(ports.lastRouterSystemPrompt.contains("sk_on"))
        assertTrue(res.skillId == "analyze_universal" || res.skillId == "sk_on")
        // 仅 1 套评分方案启用时直接选用，不传多余 rubric 菜单
        assertEquals(rbOn.name, res.rubricName)
    }

    @Test
    fun singleEnabledSkillAndRubricSkipRouterLlmCall() {
        val rbOn = RubricPresets.all().first().copy(enabled = true)
        val rbOff = RubricPresets.all().last().copy(enabled = false)
        val ports = FakePorts(
            automation = AutomationConfig(autoSelectSkill = true, autoSelectRubric = true, autoFactCheck = false),
            customRubrics = listOf(rbOn, rbOff),
            chatResponse = """{"oneLine":"精选内容","scores":{"I":90,"L":88,"U":86,"E":85},"flags":[],"sections":{"要点":"极佳"}}"""
        )
        val body = "高质量内容全文测试，包含详尽的实验论证与可复用框架，长度足够进入完整分析流程。".repeat(2)
        val res = AnalysisPipeline(ports).analyze("知乎", "高分文章", "https://www.zhihu.com/p/666", body, "share")
        assertEquals(0, ports.routerCalls)
        assertEquals(TierTone.EXCELLENT, res.tierTone)
        // 新分析达到精选档自动点亮收藏
        assertTrue(ports.favMarkedIds.contains(res.itemId))
    }

    @Test
    fun visionMergesBodyTextAndAutoCleansImagesAfterSuccessOnly() {
        val ports = FakePorts(
            visionEndpoint = EffectiveVisionEndpoint("https://open.bigmodel.cn/api/paas/v4", "zp-k", "glm-4v-flash"),
            visionResponse = """{"oneLine":"解析完成","extractedText":"图上的关键步骤一与步骤二","scores":{"I":75,"L":75,"U":75,"E":75},"flags":[],"sections":{"总结":"好"}}""",
            autoCleanImages = true
        )
        val bodyBelowImages = "这是小红书图片下方写得很详细的笔记正文，交代了实际购买成本、避坑点和使用一个月后的真实感受。"
        val res = AnalysisPipeline(ports).analyze(
            "小红书", "", "", bodyBelowImages, "a11y",
            mediaPaths = listOf("/tmp/xhs_1.jpg"), preferVision = true
        )
        val saved = ports.findItem(res.itemId)!!
        assertTrue(saved.cleanText.contains("小红书图片下方写得很详细的笔记正文"))
        assertTrue(saved.cleanText.contains("图上的关键步骤一与步骤二"))
        assertEquals(1, ports.cleanedMediaCalls.size)
        assertEquals(listOf("/tmp/xhs_1.jpg"), ports.cleanedMediaCalls.first().second)
    }

    @Test
    fun zhihuShareSnippetOverFortyCharsStillResolvesFullLink() {
        var resolvedUrl = ""
        val fullZhihuBody = "这是通过知乎链接抓取得到的完整回答全文，包含充分的实验证据、逻辑拆解与实际案例，明显比分享文案那两行摘要丰富得多，用来验证超过四十字的知乎分享文案仍会触发链接抓取。".repeat(2)
        val ports = object : FakePorts(
            chatResponse = """{"title":"完整问题标题","oneLine":"已基于全文分析","scores":{"I":82,"L":80,"U":78,"E":80},"flags":[],"sections":{"核心":"全文清晰"}}"""
        ) {
            override fun resolveLink(url: String): ParsedPage {
                resolvedUrl = url
                return ParsedPage(
                    title = "完整问题标题",
                    text = fullZhihuBody,
                    site = "zhihu.com",
                    ok = true,
                    reason = "",
                    finalUrl = url,
                    author = "答主"
                )
            }
        }
        val shareText = "为什么很多人的深度学习笔记最终都会吃灰？ - 知乎答主的回答：核心问题在于收藏制造了虚假的掌握感，如果没有二次压缩与调用场景，再长的笔记也只是数字囤积。 https://www.zhihu.com/question/123/answer/456?utm_psn=999（分享自知乎网）"
        val res = AnalysisPipeline(ports).analyze("知乎", "", "", shareText, "share")
        assertEquals("https://www.zhihu.com/question/123/answer/456?utm_psn=999", resolvedUrl)
        val saved = ports.findItem(res.itemId)!!
        assertTrue(saved.cleanText.contains("通过知乎链接抓取得到的完整回答全文"))
    }

    @Test
    fun expandDeepAnalysisGeneratesOnceAndCachesLocally() {
        val ports = FakePorts(
            chatResponse = """{"deepSections":{"真实卖点与隐性成本":"卖的是免安装洗碗机，后续耗材另算。","冷静期自检清单":"先确认台面尺寸与水箱频率。"},"deepQuestions":["实际耗电量如何？","静音表现怎样？"]}"""
        )
        val body = "这是一篇关于桌面免安装洗碗机的深度评测与使用反馈，包含参数、耗材成本与真实缺点说明，适合做完整分析。".repeat(2)
        val id = ports.saveItem("小红书", "洗碗机测评", "", "", body, body, DedupeEngine.fingerprint(body), "a11y", emptyList(), "")
        ports.analysisCards[10L] = JSONObject().put("oneLine", "精简结论")

        val pipe = AnalysisPipeline(ports)
        val first = pipe.expandDeepAnalysis(id, 10L, "promo_guard")
        assertTrue(first.isSuccess)
        assertEquals(1, ports.chatCalls)
        assertTrue(first.getOrThrow().optJSONObject("deepSections")!!.has("真实卖点与隐性成本"))
        assertEquals(2, first.getOrThrow().optJSONArray("deepQuestions")!!.length())

        // 第二次点开应直接命中本地缓存，零网络请求
        val second = pipe.expandDeepAnalysis(id, 10L, "promo_guard")
        assertTrue(second.isSuccess)
        assertEquals(1, ports.chatCalls)
    }
}
