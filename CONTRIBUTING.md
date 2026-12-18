# 参与贡献 · Jarvis Pocket（大肥鱼）

欢迎提交代码改进、多机型适配经验，或向社区技能广场贡献高质量 `.skill` 裁判人格！

## 一、目录结构

```text
app/app/src/main/java/com/jarvis/pocket/
  capture/   无障碍读屏、原生截屏与隐私拦截规则（PrivacyRules）
  data/      SQLite（Db）、模型预设、评分规则、AES-GCM 密钥盒
  net/       OpenAI 兼容接口与端侧链接解析
  pet/       悬浮桌宠服务、手势消歧与进度视图
  skill/     认知引擎、ScoreMath、JsonExtractor、SkillStore、SkillGallery
  ui/        首页、卡片详情与对比、认知雷达、设置（含 ConfigBackup/SettingsDialogs）、技能库
  util/      线程池（AppExecutors）、离线 OCR、笔记联动（NoteSync）、通知回执
app/app/src/test/   纯 JVM 单元测试
skills-gallery/     开源技能广场静态索引与社区 .skill 模板
```

## 二、本地构建与单测

```powershell
# 运行 JVM 单元测试（Windows 中文路径下推荐使用 test.ps1）
powershell -NoProfile -ExecutionPolicy Bypass -File tools\test.ps1

# 构建 Debug/Release APK
powershell -NoProfile -ExecutionPolicy Bypass -File tools\build.ps1 assembleDebug assembleRelease
```

在标准 Linux / macOS / GitHub Actions 环境中也可直接在 `app/` 下运行：

```bash
gradle testDebugUnitTest assembleDebug
```

## 三、向技能广场投稿 `.skill`

1. 在 `skills-gallery/skills/` 下新增 `<动词_名词>.skill`（例如 `audit_news.skill`），使用纯文本键值格式：
   ```text
   名称: 技能名
   图标: 🧩
   说明: 一句话说明适用场景
   触发: share, manual
   最大字数: 12000
   输出: card
   评分: 是

   [系统提示]
   你的规则正文...
   只输出 json 对象。
   ```
2. 同步把元信息追加到 `skills-gallery/index.json`（及可选内置拷贝 `app/app/src/main/assets/gallery/`）。
3. 提交 PR 前请确认：
   - 不包含任何私有 API Key、Cookie 或 `tools/release.keystore`；
   - `testDebugUnitTest` 全部通过。
