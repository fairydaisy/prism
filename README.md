# 大肥鱼 · Jarvis Pocket

手机上的认知助手桌宠：把在小红书/知乎/淘宝/公众号看到的东西丢给它，它先把修辞剥掉，再告诉你这段内容**值不值得读、哪里在骗你**。

- 平台：Android 9.0+（minSdk 28），自签名侧载
- 当前版本：**v1.0.0-rc3**（推荐主流手机安装 `dist/jarvis-pocket-1.0.0-rc3-arm64-release.apk`，或通用包 `dist/jarvis-pocket-1.0.0-rc3-release.apk`；`-debug.apk` 仅开发自用）
- 开源协议：**MIT License**（见 [LICENSE](LICENSE)，[多机型权限与保活指南](docs/多机型权限与保活指南.md)）
- 模型：任何 OpenAI 兼容接口（DeepSeek / Kimi / 通义 / 本机 Ollama）

---

## 一、它能干什么

| 能力 | 说明 |
| --- | --- |
| 系统分享 | 任何 App 的「分享」里选「大肥鱼」，正文/链接/图片直接进来 |
| 剪贴板 | 点一下桌宠，读当前剪贴板里的链接或正文 |
| 手动喂 | App 里「喂一条」，可粘贴文字、选图片、选文件（txt/md/html） |
| 链接解析 | 分享一个链接时先自己抓正文（公众号✅ 知乎⚠️ 小红书⚠️ 通用网页✅） |
| 认知解剖 | 五维打分 + 8 段拆解 + 红旗标签 + 3 个追问 + 1 个可执行动作 |
| 技能 | 11 个预置 + `🌐 技能广场` 一键导入（含离线内置包）+ 自定义纯文本编辑与 `.skill` 分享 |
| 多视角对比 | 同一条目换技能重评后支持顶部标签零 Token 切换，并提供「⚖️ 对比视图」交叉检验 |
| 笔记联动 | 支持 Obsidian URI / Flomo API / 通用 Webhook 一键沉淀，可选高营养自动推送 |
| 桌宠 | 悬浮在最上层，吃到不同质量的内容换不同表情，弹出可点击结果胶囊 + 通知回执 |
| 认知雷达 | 档案流按天分组/搜索/折叠原文；认知雷达支持本周/近30天/全部与平台/作者信源质量排行 |

---

## 二、安装

1. 把 `dist/jarvis-pocket-1.0.0-rc3-arm64-release.apk`（主流 64 位安卓机）或通用包 `dist/jarvis-pocket-1.0.0-rc3-release.apk` 传到手机安装（允许「未知来源」；受限设置/保活步骤见 [docs/多机型权限与保活指南.md](docs/多机型权限与保活指南.md)）。
2. 首次打开先点「看示例卡片」看成品；再按首页「3 分钟上手」的提示：配模型 Key → 开读屏服务 → 给悬浮窗权限。
3. 原来装过 `-debug` 包的，换 `-release` 包前先在「设置 → 配置备份」导出一份配置（不带密钥版导入后会沿用本机 Key），再卸载旧包装新包，粘回 API Key 即可。
4. 发布签名文件在 `tools/release.keystore` + `tools/keystore.properties`，**丢了就没法给老用户升级**，务必备份；`tools/build.ps1` 一次产出 debug + release 两个包。

> 装完第一次如果桌面图标没变，是启动器缓存，重启桌面或等一会儿。

---

## 三、配置

### 1. 模型配置（必填）

「设置 → 模型配置」里有多条配置，点一条即切换，长按删除，「＋ 新增一条配置」。

出厂预置 4 条（只填了名称/地址/默认模型名，**Key 需要你自己填**）：

| 名称 | 接口地址 | 默认模型 |
| --- | --- | --- |
| DeepSeek 官方 | `https://api.deepseek.com/v1` | `deepseek-chat` |
| 月之暗面 Kimi | `https://api.moonshot.cn/v1` | `moonshot-v1-8k` |
| 阿里通义千问 | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-plus` |
| 本机 Ollama | `http://192.168.1.8:11434/v1` | `qwen2.5:7b` |

每一行的含义：

- **名称**：你自己认的名字，随便写
- **接口地址**：以 `/v1` 结尾，不要带 `/chat/completions`
- **API Key**：`sk-` 开头那一串；**Tracking ID（UUID 带横杠）不是 Key**
- **模型名**：要填接口方真实的模型 id

填完点「测试连接」，会真的发一次最小请求，把耗时/模型/原始报错显示出来。

### 2. 看图模型（可选）

只有想让它「读截图」时才需要配。「设置 → 看图模型」填一个能看图的模型，默认：

- 地址 `https://dashscope.aliyuncs.com/compatible-mode/v1`
- 模型 `qwen-vl-plus`

（DeepSeek 的 `deepseek-chat` 不能看图，所以看图链路必须单独配一个。）

### 3. 链接解析（可选，含「远程解析」）

> 完整配置步骤见 [docs/远程解析.md](docs/远程解析.md)：电脑上 
ode tools/parse-server.js，手机填 http://<电脑IP>:8787/parse，防火墙放行 8787，知乎/小红书要放 Cookie。


- **解析服务地址**：如果你在自己电脑上跑了一个能抓正文的服务（比如包了 `agent-reach`、`xiaohongshu-mcp` 的 HTTP 壳），填这里，App 会先问它
- **知乎 Cookie**：知乎未登录一律 403/跳首页。从浏览器登录知乎后复制整段 Cookie（含 `z_c0`、`d_c0`、`_xsrf`）粘进来，就能抓知乎正文了

---

## 四、评分模型

五维，各取 `0 / 25 / 50 / 75 / 100`：

| 维度 | 权重 | 0 分 | 100 分 |
| --- | --- | --- | --- |
| A 论证结构 | 25% | 情绪宣泄或纯结论 | 可复现的推理链且有边界条件 |
| B 证据质地 | 25% | 无来源 | 数据+方法+可复现 |
| C 推理洁净 | 20% | 诡辩 | 主动处理反例 |
| D 信息密度 | 15% | 全是废话 | 句句有用 |
| E 认知层级 | 15% | 骂人 | 处理了「我可能错在哪」 |

```
总分 = 0.25·A + 0.25·B + 0.20·C + 0.15·D + 0.15·E − 3 × min(红旗数, 4)
```

等级：`≥80 高营养 / 65–79 正餐 / 50–64 快餐 / <50 垃圾食品`（红旗 ≥3 降一档）。

红旗标签固定 8 个：紧迫稀缺、社会认同堆砌、无源权威、情绪代替论证、信息不对称、假两难、幸存者偏差、绝对化断言。

权重和分数线都能在「设置 → 评分规则 → 改权重和分数线」里改，改完立刻生效。

---

## 五、技能

### 预置的 6 个

| id | 名称 | 干什么 |
| --- | --- | --- |
| `dissect_argument` | 🔍 认知解剖 | 默认技能，完整 8 段解剖 |
| `analyze_claims` | 🧐 观点核查 | 把观点挑出来逐个核对证据 |
| `verdict_quick` | 💬 一句点评 | 只给一句话 + 一个分数 |
| `trace_persuasion` | 🌊 情绪溯源 | 找出它想让你产生什么情绪 |
| `audit_pitch` | 🛒 剁手守卫 | 带货/种草内容专用 |
| `reframe_models` | 🧠 换个脑子 | 28 个心智模型里挑 1–3 个重看一遍（默认关闭） |

命名规范借自 fabric 的 pattern：`动作_对象`，如 `analyze_claims`（分析论点）、`extract_wisdom`（提炼智慧）。

### 自定义

「设置 → 管理技能」→ 点卡片直接改纯文本：

```
名称: 我的技能
图标: 🧩
说明: 一句话说明它干什么
启用: 是
触发: share, manual
最大字数: 12000
输出: card
模型: deepseek-chat
最大输出: 1600
温度: 0.2

[系统提示]
你是……

[用户提示]
【正文】{{text}}
```

- 上面的键值行就是技能配置，**不写就用默认值**
- `[系统提示]` 是模型的身份和规则，`[用户提示]` 是每次喂进去的内容模板
- 可用变量：`{{app}}` `{{title}}` `{{url}}` `{{text}}`
- 输出想吃上卡片，就在系统提示里要求只输出同一个 JSON 结构（照抄 `dissect_argument` 的那段）
- 右上「＋ 新建」从模板起一个自定义技能；长按卡片删除
- 想看它等价的 JSON，点「看 JSON」

---

## 六、桌宠

- **单击**：在小红书/知乎/微博/B站/公众号文章等白名单内容页直接读屏（微信聊天页受隐私保护，不读屏）；其余页面自动兜底**读剪贴板**；图文连拍期间单击可**提前结束连拍**
- **双击**：打开大肥鱼主界面（不误触读屏）
- **长按**：弹出快捷菜单（读剪贴板 / 打开大肥鱼 / 先睡一会儿）
- **拖动**：自由调整位置；睡觉或设置里收起后，回到首页不会强行复活，需要时去「我的 → 桌宠」召唤
- 吃到内容后按质量换表情，并弹出 6 秒轻量结果胶囊（点击直达卡片页）+ 静音通知回执（素材来自 [dsh-pet](https://github.com/whisper-h/dsh-pet)，MIT）
- 「进入 App 自动读」默认关闭，可在「我的 → 进入 App 自动读」手动开启（开启后微信也仅识别公众号文章窗口，绝不读取聊天窗口）

### 截图这条路（不需要任何 Key）

知乎、小红书的正文都在登录态后面，抓不到是常态。最省事的办法是**截图**：

1. 在知乎/小红书里截整页图；
2. 分享 → 大肥鱼（或「喂一条 → 选图片」）；
3. App 用**离线中文 OCR**（ML Kit，模型内置）把图上的字读出来，再走完整评分。

日志里出现 `OCR：485 字，按正文分析` 就说明识别成功了。代价是 APK 大了一圈（约 59MB）。

---

## 七、已知限制

- **知乎**：未登录必 403 或跳首页。App 会明确告诉你「要登录」，不会拿首页推荐流当正文乱评。要抓正文请在设置里粘 Cookie，或者直接截图走 OCR。
- **小红书**：正文要登录才给，一般只能拿到标题和摘要。截图 + OCR 最靠谱（看图模型可选，OCR 不需要）。
- **录屏**：ML Kit 只吃静态图，录屏要抽帧才行，暂未实现；先用截图。
- **图片分享**：部分 App 分享图片时不带 URI 读权限，会读不到。改用「喂一条 → 选图片」。
- 首次装完桌面图标若还是默认小人，重启桌面。

---

## 八、自己构建

```powershell
# 一次性准备（下载 JDK17 / Android SDK / Gradle，已下载过会跳过）
node tools\fetch-tools.js
powershell -NoProfile -ExecutionPolicy Bypass -File tools\setup-toolchain.ps1

# 改代码后编译
powershell -NoProfile -ExecutionPolicy Bypass -File tools\build.ps1

# 装到手机
powershell -NoProfile -ExecutionPolicy Bypass -File tools\dev.ps1 install
```

产物在 `app/app/build/outputs/apk/debug/app-debug.apk`。

> 工程放在中文路径下也没问题（`app/gradle.properties` 里开了 `android.overridePathCheck`）；
> 沙箱环境里 `%USERPROFILE%\.android` 不可写，所以工具链全部落在 `toolchain/` 里。

---

## 九、目录

```
app/                      Android 工程（Kotlin，Views + AppCompat）
  app/src/main/
    java/com/jarvis/pocket/
      data/   Db Presets Scoring Settings Vision
      net/    Llm LinkResolver
      skill/  SkillEngine SkillStore SkillText
      pet/    PetService Mood
      ui/     MainActivity ShareActivity CardActivity ClipActivity SettingsActivity SkillsActivity
      util/   Logx Media
    assets/
      skills/ 6 个预置技能（首次运行转成 .skill 纯文本）
      pet/    角色图 + 10 张表情
    res/mipmap-*/ 应用图标（由 tools/make_icons.py 生成）
tools/                    fetch-tools.js setup-toolchain.ps1 build.ps1 dev.ps1 make_icons.py
docs/                     使用说明、真机联调
dist/                     编译好的 APK、图标、截图
toolchain/                JDK17 / Android SDK / Gradle（不入库）
```

---

## 十、协议

- 本项目代码：自用，未指定协议
- 角色素材：来自 [dsh-pet](https://github.com/whisper-h/dsh-pet)，MIT
- 技能命名规范：参考 [fabric](https://github.com/danielmiessler/fabric)，MIT
- 28 模型清单：参考 [cc-thinking-skills](https://github.com/tjboudreaux/cc-thinking-skills)，MIT


## v0.7.0 新增（2026-12-02）

### 读屏连拍（解决小红书图文笔记）
点桌宠后进入 6 秒窗口：立刻截第 1 页，之后每 900ms 截一张、最多 5 张；每页独立 OCR，合并时按「【第 1 页】…【第 5 页】」分隔，模型能看出翻页顺序。

- 触发：文字不足 200 字，或在 小红书 / 抖音 / B站 / 微博（主要内容在图里）时必定连拍。
- 截图用无障碍原生 `takeScreenshot`（Android 11+），**不需要录屏授权**；自动裁掉状态栏与导航条。
- 用法：点桌宠 → 立刻往左滑图片 → 停手等 10 秒 → 回档案看卡片。
- 5 张图各存 `files/media/shot_*.jpg`（160–270KB），只在手机本地，不上传。

### 4 个新增认知技能（默认停用）
设置 → 技能库 → 点「▶ 启动」才生效：

| id | 名称 | 用途 |
| --- | --- | --- |
| `scan_fallacies` | 🕵️ 谬误扫描 | 24 条谬误清单逐条比对，每条必须引出 ≤15 字原文，一段最多报 5 条 |
| `rate_cognition` | 🧭 认知层级 | 只评 E 维：情绪宣泄 / 站队 / 就事论事 / 有元认知 / 可自我反驳 |
| `steelman_check` | 🛡️ 钢人检验 | 先重建最强善意版本（显式标出「我补的前提」），再做压力测试 |
| `trace_argument` | ⛏️ 前提考古 | 挖 3–5 条未言明前提，标「常识/需证据/可能错」，指出哪条一倒结论就塌 |

来源：谬误分类学（亚里士多德《辩谬篇》→ 现代非形式逻辑教材，公有领域）、Rapoport 钢人规则、图尔明模型的隐含前提（argument mining 的 AMELIA/WIBA 标注范式）；命名与输出结构参考 fabric（MIT）与 cc-thinking-skills（MIT）。提示词正文全部自写，未复制第三方代码。

### 其它
- 桌宠点击失败改用 Toast 反馈（「读屏没开」「这页读不了」），并写 `files/jarvis.log`。
- 版本 `versionCode=10`、`versionName=0.7.0`。
