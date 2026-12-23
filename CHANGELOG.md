# 更新日志

## v2.7.0-beta1（2026-12-23）

### 极简画廊编辑风重构 + 深度全貌懒加载 + 滚屏深度可调
- **全站 UI 重构（Gallery Editorial）**：采用纯粹白底 / 深邃墨底 + 雪花石膏分组面 + 发丝分割线 + 严格三阶正文排版与等宽数字评分；新增无边框 `EditorialTabStrip` 替换分段按钮与装饰小胶囊；收件箱改为杂志目录流，卡片详情采用杂志引文竖线与丝滑展开动画。
- **按需懒加载「深度全貌」**：日常保持极简快读卡（约 2 秒），卡片底部新增折叠栏「展开深度全貌」，按需生成 450–750 字完整分析与延伸追问并永久缓存本地（同步写入 Markdown 导出）。
- **技能对齐默认评分方案**：智能路由未命中用户自定义评分方案时，自动对齐当前技能配套的内置标尺，避免技能与评分方案错配。
- **滚屏深度三档可调**：新增「最大滚屏深度」设置（精简 / 标准 / 深度），默认提升为购物 12 / 浏览器 15 / 知乎 18 屏，购物平台容忍连续无新增 3 屏以越过纯图分割带，仍保持推荐流与订单支付页硬刹停。
- **电商无障碍垃圾标题过滤**：清洗规则新增过滤 `"宝贝按钮已选中"`、`"评价按钮未选中"`、`"选项卡"`、`"加入购物车"` 等电商控件噪声词。

## v2.6.0-beta1（2026-12-23）

### 7+7 极简默认体系 + 三管齐下评分校准 + 安全分享模式
- **精简 7 大核心技能并设默认**：清理 10 个旧版 V1 遗留技能资产，默认启用「7 大核心技能 + 7 套对应评分方案 + 无人驾驶 + 智能匹配」（后台「切入应用自动读」仍默认关闭防误耗 Token）；每张卡片压缩至 120–180 字高密度情报卡，卡片评分维度条默认折叠。
- **评分三管齐下校准**：7 套内置方案全部取消红旗双重扣分（仅警示不扣分），上调同体裁评分锚点，引入单调保序曲线 `calibrateScore(raw) = round(100 * (raw/100)^0.75)`。
- **浏览器与 6 大电商差异化读屏**：浏览器复用知乎慢拖读全文，购物软件采用多屏图文 + 首屏 1 图 + 全程隐私硬拦截。
- **三档分享导出与一键导入**：支持「亲友免配置分享包（强制剔除 Cookie 与笔记）」「纯模板分享」「本人换机全量备份」，支持系统「用棱镜打开」与「分享到棱镜」导入 `.json` 配置包并附 [SHARE_GUIDE.md](SHARE_GUIDE.md)。

## v2.5.1-beta1（2026-12-22）
- 桌面图标背景统一为 App 主色蓝紫 `#4F5BD5`；极简悬浮球改为中间透明、双层高对比蓝紫环 `HollowOrbView`。
- 根治知乎分享链接尾部中文吞入与短文本漏抓，新增离线 `WebViewFetcher` 兜底；优化知乎自动滚屏慢拖防飞滑与文末刹停。

## v2.0.0-alpha1（2026-12-18）

### 全面推倒重建 · Jetpack Compose + Material 3 极简认知工具架构
- **独立并存与 Git 归档**：旧版 `v1.0.0-rc3` 已完整归档至 Git 分支 `legacy/v1` 与标签 `v1.0.0-rc3-legacy`；V2 采用独立开发包名 `com.jarvis.pocket.v2` 与旧版并存安装，互不覆盖，并内置 **一键导入旧版 `dafeiyu-config.json`**。
- **视觉与交互重构（对标 Cubox + Linear）**：
  - 全新自适应几何矢量桌面图标（`ic_launcher_foreground.xml` / `ic_launcher_background.xml`），移除旧版像素 Q 版图标与 UI 内的系统 Emoji 图标，统一采用 Material Rounded 线性矢量图标与克制靛蓝/深邃暗黑双主题（`JarvisV2Theme`）。
  - 三栏信息架构：`收件箱`（按日分组卡片 + 搜索 + `+` 快捷输入）/ `工作台`（技能 · 评分插件 · 质量雷达）/ `设置`（纯配置行 + 极简 6dp 状态圆点条，精简冗余灰字）。
  - `FloatingOrbService` 默认采用 48dp 极简悬浮球（支持在设置中一键切回「大肥鱼皮肤」）。
- **解耦可插拔评分插件与分数校准**：
  - 新增独立「评分插件」总开关与可视化 **Rubric 编辑器**（`ScoringRubric` / `RubricStore`）：支持自由增删维度、编辑名称与权重、独立开关红旗与扣分值、自定义档位分数线。
  - 废除 0/25/50/75/100 断崖跳档，改用 **0–100 连续锚点校准**；默认「日常阅读均衡」方案（信息增量 30% + 逻辑清晰 25% + 实用启发 25% + 证据支撑 20%，红旗仅提示不扣分 `flagPenalty = 0`，精选 ≥80 / 推荐 65–79 / 速览 45–64）。
- **查重防误判与原文可读性清洗**：
  - 修复不同文章（如知乎 A 与 B）误判重：取消读屏失败静默回退剪贴板的隐蔽逻辑，引入「`canonicalUrl` 优先 + 清洗后有效正文 SHA-256 指纹（≥120 字）」双维度判重，同时拦截知乎安全验证/未登录壳子。
  - 新增 `ContentCleaner` 与无障碍屏幕边界过滤（`ReadAccessibilityService`），自动剔除点赞/赞同/收藏/评论/关注/IP 属地/底栏噪声并合并碎行重排段落；卡片详情分离「解析结果」与「干净原文」视图，并提供按需「AI 精修排版」。
- **多模态看图预设扩展**：
  - 内置 **DeepSeek 原生看图 `deepseek-flash`（直接复用主模型 Key）**、**智谱免费 `glm-4v-flash`**、**硅基流动 `Qwen2.5-VL-72B`** 与自定义端点，看图失败自动降级至本地增强版 ML Kit OCR。
- **构建与测试验证**：22 项纯 JVM 单元测试全部通过（`tools/test.ps1`）；`dist/jarvis-pocket-2.0.0-alpha1-arm64-release.apk` 体积 **19.7 MB**。

## v1.0.0-rc3（2026-12-17）

### 前四项高优体验与评分校准升级
- **系统分享无阻塞 + 多图连享**：`ShareActivity` 接收文本或复制图片后立即 `finish()` 释放前台窗口（不再卡屏等待分析完成）；支持 `ACTION_SEND_MULTIPLE` 多选截图分享（最多 6 张），串行 OCR 自动去重拼接后合并分析。
- **评分去重罚与阈值校准**：
  - 移除 `ScoreMath.computeGrade` 中“红旗 ≥3 强行再降一档”的双重惩罚，与说明公式保持一致。
  - 默认 `tLow` 由 45 校准至 **35**（与 `CALIB` 提示词“普通自媒体 40–60 分”对齐），并新增 `ScoreMath.normalizeFlags` 将红旗上限收敛为 3 个最确凿标签且要求附原文引用。
- **内存、冷启动与 QA 清理**：
  - `ScreenShot` 复用固定线程并移除静态全屏 Bitmap 缓存，`ReadService` 连拍每页存图后立即 `recycle()` 释放原生内存，大幅降低连拍峰值占用。
  - `JarvisApp` 密钥加密迁移改为一次性标记避免冷启动重复写盘；桌宠存活期间不再在后台 5 分钟静默关闭读屏；`Media.cleanupOld` 改走 `Db.get(ctx)` 单例。
  - 修复新增技能「通用深度解析」图标冲突（`🧭` → `🧪`）与 `README.md` 最低系统版本标注（Android 9.0+）。
- **深色模式与配置顺滑度**：
  - 新增 `values-night/colors.xml` 与 `values-night/themes.xml` 适配系统深色模式，气泡、搜索框及长图导出同步适配主题底色。
  - 新增 `WindowInsetsCompat` 统一边距扩展 `applySystemBarsPadding`（替换反射 `status_bar_height` 读取）并补齐图标按钮 `contentDescription`。
  - 「看图模型」新增 **「直接复用当前主模型看图」** 开关，适配 Qwen-VL / Gemini / GPT-4o 等多模态模型。

## v1.0.0-rc2（2026-12-17）

### 架构深度优化（Phase 1 + Phase 2）
- **稳定性与安全加固**：
  - 修复 `ReadService.autoOff()` 在关闭自身时将系统 `ACCESSIBILITY_ENABLED` 强置 `0` 导致误关其他无障碍服务的问题（改为按剩余启用列表判定）。
  - 为 `Logx` 全方法补齐同步锁，消除多线程日志格式化及文件截断竞态。
  - 关闭 `AndroidManifest.xml` 自动备份（`allowBackup="false"`），新增 `network_security_config.xml` 与纯 Kotlin `UrlGuard`，拦截携带密钥/Token 的公网明文 HTTP 请求，同时保留局域网 Ollama/本地解析兼容性。
- **数据库与性能提升**：
  - `Db` 升至 v5：开启 SQLite WAL 模式（`enableWriteAheadLogging()`），补齐 `idx_item_hash` 与 `idx_ana_item_id` 复合索引。
  - 新增规范化内容去重指纹 `ContentHash`（SHA-256 前 128 位），同时兼容旧版 32 位 `hashCode` 无损升级。
  - `MainActivity.refresh()` 与 `CardActivity` 加载/导出全量异步化（附序列号防乱序与 `ImageSampler` 图片采样），消除主线程卡顿与大图 OOM 风险。
  - `Ocr` 复用单个中文识别客户端（闲置 45 秒自动释放）并统一串行调度到 `AppExecutors.ocr`。
- **包体积与 ABI 分包**：
  - 在 `build.gradle.kts` 启用 `arm64-v8a` / `armeabi-v7a` ABI 分包与通用包并行产出：`arm64` Release 包体积由 **48.0 MB** 降至 **19.5 MB**（较 `v0.15.0` 的 `56.0 MB` 缩减 **65.2%**）。
- **主链路解耦与网络韧性**：
  - 新增 `LlmErrors.kt`（错误分类、`CancelToken`、`Retry-After` 解析与指数退避重试）；`Llm` 支持 `429/5xx/超时` 自动退避重试、取消中断，以及看图上传前自动缩放/JPEG 压缩。
  - 抽取纯 Kotlin 站点解析器 `SiteAdapters.kt`（`XiaohongshuAdapter`、`ZhihuAdapter`、`WeChatAdapter`、`GenericHtmlAdapter`）与核心编排管线 `SkillPipeline.kt`（端口接口 `SkillPorts` 注入）。
  - 拆分 `CardActivity` 为 `CardActivity` + `CardViewRenderer` + `CardExportHelper`，内存快照瞬时切换多技能视角并支持重评弹窗一键取消。
- **测试覆盖**：JVM 单元测试由 16 项扩展至 **32 项全部通过**（新增 `ContentHashTest`、`LlmErrorAndGuardTest`、`SiteAdaptersTest`、`SkillPipelineTest`）。

## v1.0.0-rc1（2026-12-16）

### 路线 B · 开源就绪与工程基建
- **架构解耦**：拆分 `SettingsActivity`（→ `ConfigBackup`、`SettingsDialogs`）、`PetService`（→ `PetSpinRing`、`PetGestures`）、`SkillEngine`（→ `ScoreMath`、`JsonExtractor`）与 `ReadService`（→ `PrivacyRules`），全工程线程收口至 `AppExecutors`。
- **纯 JVM 单元测试**：新增 `ScoreMathTest`、`JsonExtractorTest`、`SkillTextTest`、`PrivacyGuardTest`（16 个用例），并提供 `tools/test.ps1` 适配 Windows 中文路径测试执行；同时修复 `ScoreMath.normalizeScores` 小写键配空白字符串数字的边界 Bug。
- **R8 混淆与瘦身**：Release 构建开启 `isMinifyEnabled` 与 `isShrinkResources`（配合 `app/proguard-rules.pro` 保留四大组件与 ML Kit OCR）。
- **`.skill` 技能广场**：新增 `skills-gallery/` 静态索引与 4 个精选社区技能（论文质检、合同/租房防坑、职场黑话翻译、财报/理财排雷），内置 `assets/gallery/` 离线兜底；`SkillsActivity` 新增 `🌐 广场` 入口支持预览与一键导入。
- **开源仓库基建**：新增 `.gitignore`（严格排除签名密钥与本地工具链）、`LICENSE`（MIT）、`CONTRIBUTING.md`、`.github/workflows/android-ci.yml` 与 `docs/多机型权限与保活指南.md`。

## v0.15.0（2026-12-16）

### 路线 A · 个人认知外骨骼闭环
- **底座与缺陷修复**：新增 `AppExecutors` 统一线程池与 `Db.get(ctx)` 单例（`Db` 升至 v4，新增 `author` 列并无损保留历史）；修复自定义「评分权重与分数线」未实际参与 `SkillEngine` 计算的 Bug；消除 `LinkResolver` 静态 Cookie 并发竞态并提取小红书/知乎/公众号作者名。
- **多技能视角切换与同屏对比**：同一条目重评多个技能后，`CardActivity` 顶部自动出现横向视角标签与「⚖️ 对比视图」，支持零 Token 切换与交叉检验。
- **个人笔记库联动**：新增 `NoteSync`，支持 Obsidian URI、Flomo API、通用 Webhook（兼容 Memos/Blinko/n8n）一键推送及高营养自动推送。
- **来源与作者认知雷达**：`ReportActivity` 支持「本周 / 近 30 天 / 全部」切换，新增「来源质量雷达（平均分 + 垃圾占比）」与「高营养信源 vs 高频踩坑榜」。

## v0.14.0（2026-12-16）

### 隐私与核心修复（P0）
- **「进入 App 自动读」默认关闭**：避免首次开启无障碍后后台自动烧 token 或意外读屏。
- **微信隐私硬防线**：`ReadService` 仅允许在微信内置浏览器/公众号文章窗口（WebView / BrandService）读屏，拦截聊天窗口（`LauncherUI` / `ChattingUI` / 语音输入等特征），绝不读取私聊内容。
- **修复桌宠手势冲突与强制复活**：改为 240ms 单/双击消歧（单击读屏或兜底读剪贴板、双击打开主界面不误触读屏、长按呼出快捷菜单含「读剪贴板 / 打开大肥鱼 / 先睡一会儿」）；记录 `pet_dismissed` 状态，用户主动收起后回到主界面不再强行复活。
- **卡片页恢复可折叠「抓到的原文」**：默认折叠（不拉长分享长图），点击展开查看 OCR/读屏实际识别文本并支持划词复制。

### 体验打磨与债务清理（P1）
- **恢复轻量结果反馈**：分析完成后桌宠弹出 6 秒可点击悬浮胶囊（分数 · 等级 + 一句话，点击直达卡片）并发送静音系统通知回执（Android 13+ 按权限生效）。
- **恢复剪贴板兜底 & 连拍进度反馈**：非白名单 App、微信聊天页或未开读屏时单击桌宠自动读剪贴板（兼容 Android 10+ 窗口焦点机制）；图文连拍显示 `连拍 X/5 · 点我结束` 状态胶囊、支持单击提前结束并自动去重相邻重复页 OCR。
- **设置页与技能库重构**：模型配置新增显式「编辑」入口；高级设置重新露出「看图模型」「链接解析与 Cookie」「评分权重与分数线」；技能库合并「启用/默认」为单选「✓ 当前使用 / 设为当前」，手动「喂一条」支持选择全部技能。

## v0.5.1（2026-12-01）

### 新：桌宠直接读屏（小红书 / 知乎 / 微博 / B站 / 公众号 / 淘宝 / 京东 / 抖音）
- 新增无障碍服务 `capture/ReadService.kt` + `res/xml/accessibility_read.xml`：
  点桌宠时读一次当前页面的文字，**不截图、不需要 Cookie、不需要网络**，读完立刻分析。
- 只认白名单里的 App（`WATCH`），其余情况自动退回「读剪贴板」，不会乱读你的聊天记录。
- 设置页新增「读屏」区块：显示是否已开启，可一键跳转系统无障碍设置。

### 修：桌宠表情白底
- 新增 `tools/make_memes_alpha.py`：从四边洪水填充抠白底，10 张表情包全部变透明（人物内部的白色裙摆/眼白不受影响）。

### 修：气泡被屏幕边缘切掉
- `PetService` 记住用户拖到的 `userX/userY`，气泡弹出时按实测宽高往屏内推，气泡收起后自动回到原位。

### 改：读屏未开时的提示
- 站在小红书/知乎上点桌宠、但读屏被系统关掉时，直接气泡提示「设置 → 读屏 → 去开启」，不再跳去只有剪贴板的页面。

## v0.5.0（2026-12-01）

### 新：读屏能力（第一版）
- 新增 `ReadService` 无障碍服务、8 个站点白名单、`readNow()` 节点遍历（跳过系统窗口、节点预算 4000、截断 12000 字）。
- `PetService` 单击行为从「读剪贴板」改为「有白名单页面就读屏，否则读剪贴板」。

## v0.4.1（2026-12-01）

### 改：闹钟按钮恢复实心圆底
- `bg_circle_accent.xml` 回到「实心头发色圆」，`ic_alarm.xml` 回到白色图标（上一版误把"透明"做在了按钮上）。
- 真正该透明的是**点醒醒之后弹出的桌宠浮窗**，见下条。

### 修：桌宠浮窗白底 + 开局闪三个大肥鱼
- 新增 `tools/make_pet_base.py`：从三视图立绘裁出**正面单只**、白底抠成透明，输出 `assets/pet/base.png`（478×640）。
- `PetService` 默认形象改用 `base.png`，`setMeme` 的兜底也从 `character.png` 换成 `base.png`，ImageView 背景显式设为透明。
  → 不再闪「三只大肥鱼」，浮窗也不再糊一块白板。

### 改：双击睡觉
- 桌宠接 `GestureDetector`：**单击 = 读剪贴板**，**双击 = 睡觉**（换睡脸 → 淡出 → 停止服务），**长按 = 打开大肥鱼主界面**。
- 开场气泡改成「单击我：读剪贴板 ／ 双击我：睡觉　长按我：打开大肥鱼」。

### 新增：离线中文 OCR（截图/录屏这条路）
- 依赖 `com.google.mlkit:text-recognition-chinese:16.0.1`（模型打包进 APK，离线可用，**不需要任何 Key**）。
- 新增 `util/Ocr.kt`：后台线程阻塞式识别，25s 超时，失败写日志不抛异常。
- `Engine.analyze`：只有图片且**没配看图模型**时，先跑 OCR，认出 ≥20 字就按正文走完整评分；不够才落到「看图模型」流程。
- 抓取失败卡片改成四条路，第一条就是「截图整页 → 分享给大肥鱼（我用本地 OCR 读图上的字）」。

> 为什么加 OCR：知乎、小红书的正文都在登录态后面（`302` 到 `/login` 或首页），抓取再努力也拿不到；截图是唯一不依赖登录的入口，而看图模型要另配 Key，OCR 不要。

## v0.4.0（2026-12-01）

### 改名
- App 显示名从「贾维斯」改为「**大肥鱼**」（`strings.xml`），分享面板、桌面图标、标题栏一致。

### 修：小红书 / 知乎链接识别
- 新增 `net/Sources.kt`：先按**域名**判断来源（`xhslink.com`/`xiaohongshu.com`→小红书，`zhihu.com`→知乎，`weibo`/`douyin`/`bilibili`/`taobao`/`mp.weixin.qq.com` 同理），再退中文关键词。
  以前只匹配中文，纯英文短链一律变成「分享」，所以看起来"没识别"。
- `ShareActivity`、`ClipActivity` 统一走 `Sources.of()`，并先抽链接再判来源。

### 修：小红书正文
- `LinkResolver.xiaohongshu()`：解析页面里 `window.__INITIAL_STATE__` 的 JSON，取 `noteDetailMap[*].note`，拼「作者 / 标题 / 正文 / 话题标签」。
- 拿不到才退 `og:description`（≥60 字可用）；再不行按「要登录」或「纯图/纯视频」给出两种不同的失败原因。

### 修：知乎回答链接
- 重定向守卫的正则从 `/(question|p)/` 扩到 `/(question|p|answer|zvideo)/`，回答链接被重定向到首页时不再把推荐流当成正文。
- 新增 `zhihuEmbedded()`：`<script id="js-initialData">` 里的 `initialState.entities.answers|articles[*].content`，`RichText` 取不到时兜底。

### 新增：小红书 Cookie
- 设置 → 链接解析，多一个「小红书 Cookie」；`Settings.cookieFor(url)` 按站点挑 Cookie，抓取时对知乎/小红书都生效。
- 抓取失败卡片改成三条可操作的路：① 在浏览器打开 ② 复制正文再喂 ③ 粘站点 Cookie。

### 新增：卡片页「在浏览器打开这条链接」
- `CardActivity.openLinkButton()`：有 `itemUrl` 就显示按钮，点了用系统浏览器打开。

### 换肤：黑色图标 + 透明闹钟 + 大肥鱼头发色
- `colors.xml` 新增 `hair=#5060A0`（从角色立绘头发取样）、`hairDeep`、`hairSoft`、`icon_bg=#111114`；`accent` 跟随变为头发色。
- `themes.xml` 的 `colorPrimary`/`colorAccent`/`colorOnPrimary` 改为头发色系，Material Button 自动变「头发色底 + 白字」；`Chip` 文字改头发色。
- `bg_circle_accent.xml` 从「实心粉圆」改为**透明 + 按压水波**；`ic_alarm.xml` 填充色改为头发色。
- `activity_main.xml`：按钮显式 `backgroundTint=@color/hair`、`textColor=白`；状态行用 `@color/hair`；闹钟按钮 56dp、padding 12dp。
- `tools/make_icons.py` 底色由粉改**纯黑 `(17,17,20)`**，重跑生成 5 档 mipmap 与 `dist/icon-512.png`；`mipmap-anydpi-v26/ic_launcher{,_round}.xml` 背景改 `@color/icon_bg`。

### 新增：技能启动 / 停止
- 技能卡右上角 chip 变成按钮：启用时显示「⏸ 停止」，停用时显示「▶ 启动」；点击即 `SkillStore.write(s.copy(enabled = !enabled))` 并重绘。
- 停用的技能卡 `alpha=0.55f`；防呆：至少要留一个启用，否则提示「至少留一个技能在跑」。
- 主界面状态行改为「我的技能：**启用数/总数**」。

### 实测记录（vivo V2454A / Android 16）
| 输入 | 识别 | 抓取结果 |
| --- | --- | --- |
| `https://www.xiaohongshu.com/explore/65f0…abcd` | 小红书 ✅ | `ok=false`，被跳 `/404`（假笔记 id） |
| `https://xhslink.com/a/AbCdEf123` | 小红书 ✅ | `ok=false`，被跳 `/login`（要登录） |
| `https://www.zhihu.com/question/21026672` | 知乎 ✅ | `ok=false`，被跳首页（要登录） |
| `https://www.zhihu.com/question/21026672/answer/123456` | 知乎 ✅ | `ok=false`，被跳首页（要登录） |

结论：**来源识别已修好**（以前三条全是「分享」）；**正文抓取仍被两家的登录墙挡住**，必须粘贴 Cookie，或走「复制正文 / 截图」。抓取失败时现在会诚实说明原因，并在卡片里给出按钮，不再拿登录页/推荐流去评分。

## v0.3.0
- 去掉「认知档案」大标题；状态行显示当前模型 + 技能数。
- 桌宠按下限距判定表情（高营养/正餐/快餐/垃圾食品/有毒/失败/睡着/长文/警觉/得意），素材来自 dsh-pet（MIT）。
- 技能 id 改为 fabric 命名法：`dissect_argument` / `analyze_claims` / `verdict_quick` / `trace_persuasion` / `audit_pitch`；新增 `reframe_models`（28 个心智模型合并成一个技能，默认停用）。
- 技能存储从 JSON 改为**纯文本**（`.skill`），可在 App 内直接改；`SkillStore` 按 `.seeded` 标记增量播种，升级不会丢用户改过的技能。
- 图片分享 / 选图片 / 选文件（txt、md、html）；看图模型可单独配置（默认 `qwen-vl-plus`）。
- 链接解析：知乎（含 Cookie）、公众号、通用网页；小红书尽力而为。
- 评分权重与分数线可在设置里改，公式实时显示。

## v0.2.0
- 多条模型配置（写入即用、可切换、长按删除），出厂四条预设。
- 单条删除（长按档案卡片）。
- 标题自动回填。
- 技能库页面（卡片列表 + 纯文本编辑 + 看 JSON + 新建/删除）。
- 桌宠常驻、点桌宠读剪贴板。

## v0.1.0
- 系统分享 → 大模型打分 → 卡片 + 悬浮气泡；五维评分（论证结构/证据质地/推理洁净/信息密度/认知层级）+ 8 个红旗标签；本地粗评兜底。

## v0.7.0（2026-12-02）

- 读屏连拍：点桌宠后 6 秒内每 900ms 截一张，最多 5 页，各自 OCR 后按【第 N 页】合并（实测 5 页共 1472 字）。
- 无障碍原生截图：补 `canTakeScreenshot`，无需录屏授权；裁掉状态栏与导航条。
- 图文 App（小红书/抖音/B站/微博）即使文字很多也连拍；其它 App 文字够多则只截 1 张。
- 新增 4 个认知技能（默认停用）：谬误扫描 scan_fallacies、认知层级 rate_cognition、钢人检验 steelman_check、前提考古 trace_argument。
- 桌宠点击失败改用 Toast 反馈（读屏未开 / 这页读不了），并补日志。

