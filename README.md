# 棱镜 · Prism

极简、高信息密度的移动端 AI 认知阅读与信息提纯工具：把知乎、小红书、公众号、浏览器文章、电商商品页或长截图交给它，自动剥离互动噪声与营销话术，按 7 大核心技能与可插拔校准评分输出 **120–180 字极简情报卡**，并支持按需一键展开完整深度全貌。

- **平台**：Android 9.0+（`minSdk 28` / `targetSdk 35`），BYOK（自带密钥）+ 自签名侧载
- **当前版本**：**`v2.7.0-beta1`**（`versionCode = 108`，包名 `com.jarvis.pocket.v2`，可与旧版 V1 并存安装）
- **下载安装**：前往 GitHub Releases 下载纯净版 `prism-2.7.0-beta1-arm64-release.apk`（不含任何预设密钥或个人数据）
- **开源协议**：MIT License（见 [LICENSE](LICENSE)）
- **相关文档**：[分享与配置包指南](SHARE_GUIDE.md) · [更新日志](CHANGELOG.md) · [多机型权限与保活指南](docs/多机型权限与保活指南.md) · [远程解析说明](docs/远程解析.md)

---

## 核心特性

| 模块 | 能力说明 |
| --- | --- |
| **极简画廊编辑风 UI** | Jetpack Compose + Material 3。纯粹白底 / 深邃墨底 + 雪花石膏分组面 + 发丝分割线 + 严格三阶正文排版与等宽数字（`tabular-nums`）评分，浅/深色双主题适配。 |
| **极简情报卡 + 深度全貌** | 日常分析硬约束为「1 句结论 + 2–3 个短小节」（约 2 秒、省 Token）；卡片底部提供折叠栏 **「展开深度全貌」**，按需生成 450–750 字完整多维拆解并永久缓存到本地。 |
| **7 大核心技能 + 7 套校准评分** | 涵盖软广带货防坑、故事鉴真体检、科普核查专员、硬核论证拆解、日常阅读透视、热点信源还原、原子化知识卡片。默认开启无人驾驶与智能匹配，技能与默认标尺自动对齐；7 套评分取消红旗双重扣分，并引入 `raw^0.75` 保序校准曲线。 |
| **多平台智能读屏与隐私保护** | 默认极简透明空心悬浮球（保留可选「大肥鱼复古皮肤」）。支持知乎/浏览器平滑慢拖读全文、小红书图文全自动巡航、淘宝/京东/拼多多/得物/iHerb/亚马逊多屏图文读取（三档滚屏深度可调）；硬性拦截微信聊天界面及电商订单/地址/支付页。 |
| **国内免 VPN 统一模型托管** | 支持 1 个 API Key 统一接管智谱 BigModel / 通义千问 DashScope / 硅基流动 SiliconFlow（文字、看图、联网核查、音频转写），也支持按能力独立混搭 DeepSeek、Kimi、Tavily 等接口，或完全使用离线 ML Kit OCR。 |
| **三档脱敏分享与一键导入** | 支持导出「亲友免配置分享包（含模型 API，强制清空 Cookie 与笔记链接）」「纯模板分享（零隐私零密钥）」「本人换机全量备份」；支持从微信/文件管理器点击 `.json` **「用棱镜打开」** 或 **「分享到棱镜」** 一键导入。 |
| **防误判查重与知识联动** | 正文优先双维度去重（不再因知乎同一问题标题下不同回答误判重），支持本地 FTS 搜索、长图分享及 Obsidian / Flomo / Webhook 联动。 |

---

## 快速上手

1. 从 Releases 下载并安装纯净版 `arm64-release.apk`。
2. 打开 **设置 → 统一模型服务**（或「按能力独立混搭」），填入你的 API Key（如 DeepSeek、智谱免费 `glm-4-flash` / `glm-4v-flash`、通义千问或硅基流动）。
3. 在 **设置 → 悬浮球 / 读屏与采集** 中授予悬浮窗与无障碍权限。
4. 在知乎、小红书、浏览器或电商页轻点悬浮球即可自动抓屏分析；也可以通过系统「分享」发送链接或最多 6 张图片给棱镜。
5. 如需迁移或分享配置，详见 [SHARE_GUIDE.md](SHARE_GUIDE.md)。

---

## 架构与开发

- `app/app/src/main/java/com/jarvis/pocket/v2/domain/`：100% 纯 Kotlin 业务逻辑（**零 `android.*` 导入**），涵盖清洗、去重、路由、评分校准、导入导出与分析管线。
- 本地存储：Typed SQLite WAL + `StateFlow` 响应式刷新（无 Room/KSP，规避 Windows 非 ASCII 路径问题）。
- 旧版 V1 归档在 `legacy/v1` 分支（Tag `v1.0.0-rc3-legacy`），仍支持一键导入旧版 `dafeiyu-config.json`。

### 构建与测试（Windows PowerShell）

```powershell
# 运行纯 JVM 单元测试
powershell -NoProfile -ExecutionPolicy Bypass -File tools\test.ps1

# 构建 Debug + Release APK（产物输出至 dist/）
powershell -NoProfile -ExecutionPolicy Bypass -File tools\build.ps1
```

---

## 安全与隐私声明

- 本项目为 **BYOK（Bring Your Own Key）** 本地客户端，不内置任何开发者服务器或中转服务。
- 你的 API Key、站点 Cookie 仅在设备端加密存储于应用私有目录，直接请求你配置的服务商接口。
- 仓库不包含任何签名密钥（`*.keystore` / `*.jks` / `keystore.properties`）或个人数据。
- 若使用「亲友免配置分享包」，建议在模型服务商后台创建**独立且带消费额度上限的子 Key**。

---

## License

[MIT](LICENSE)
