---
description: Jarvis Pocket V2 workspace engineering, architecture, UI, and safety guardrails.
---

# Jarvis Pocket V2 — Workspace Rules

## 1. Portable Toolchain & Non-ASCII Path Constraints
- This repository resides in a non-ASCII Windows path (`贾维斯`). Never run raw system `gradle` or introduce KSP/Room annotation processors that break on non-ASCII paths.
- Always build via `powershell -NoProfile -ExecutionPolicy Bypass -File tools\build.ps1 [tasks]` (wires portable JDK 17 / Android SDK 35 / Gradle 8.9 and isolates `TEMP`/`TMP` into workspace `tmp/`).
- Always run pure-JVM unit tests via `powershell -NoProfile -ExecutionPolicy Bypass -File tools\test.ps1`.
- Portable Git is at `toolchain\git\cmd\git.exe`. Run read-only Git queries sandboxed, but run Git write operations (`checkout -b`, `commit`, `merge`, `tag`) with `BypassSandbox: true` to avoid Windows sandbox `.git/*.lock` permission errors.

## 2. Architecture Boundaries
- Keep `app/app/src/main/java/com/jarvis/pocket/v2/domain/` 100% pure Kotlin with **zero `android.*` imports** so all core business logic stays testable under `tools\test.ps1`.
- Keep local persistence on typed SQLite WAL (`AppDatabase`) + `StateFlow` revisions instead of Room/KSP.
- Keep the scoring and red-flag system strictly decoupled behind the scoring plugin master switch: when OFF, hide all scores/flags/精选 filters in UI and omit scoring fields/instructions from LLM prompts.
- **Zero hardcoded scores & zero hallucinated web links**: built-in skills must not embed hardcoded scoring scales; web fact-checking must degrade to a local verification checklist when no search provider key is configured and must never fabricate URLs.
- **Seeded upgrade safety**: whenever adding new built-in skills or rubrics, bump the seed marker (e.g. `.seeded_v2_1`) in `SkillStore`/`RubricStore` while guarding each file with `if (!f.exists())` so in-place upgrades seed new built-ins without overwriting user edits.
- **Dedupe parameter safety**: never add content-identifying query params (`v`, `p`, `mid`, `id`) to `DedupeEngine.trackingParams`; keep mobile/short video URLs normalized without collapsing distinct items.
- Never silently fall back to the clipboard when accessibility capture fails (prevents false-positive dedupe collisions across different articles).

## 3. UI & Design Invariants (Cubox / Linear Minimalist)
- **Zero Emoji icons in UI**: use Material Rounded linear vector icons (`Icons.Rounded.*`) exclusively.
- **Minimal copy**: avoid verbose gray explanatory subtitles in Settings and Studio; keep right-side values concise.
- **Row layout safety**: in `SettingRow` and similar two-column rows, give the left title natural width and constrain the right value with `Modifier.weight(1f)` + `TextAlign.End` + `TextOverflow.Ellipsis` so left titles never truncate.
- **Configuration & pager stability**: persist top-level tab/UI selection with `rememberSaveable` so toggling Dark Mode or rotating does not reset navigation state; whenever a `HorizontalPager` has dynamic `pageCount` (e.g. Inbox 3→2 when Scoring Plugin turns OFF), clamp `pagerState.currentPage` inside `LaunchedEffect(pageCount)`.

## 4. Device Co-existence, Git & Secrets
- **Never uninstall or clear data** for V1 (`com.jarvis.pocket`) or V2 (`com.jarvis.pocket.v2`) on the user's test device; always upgrade in-place with `adb install -r` to preserve the user's imported API keys and history.
- Follow feature branches + Conventional Commits + annotated/lightweight tags.
- **Never commit or expose** `tools/release.keystore`, `tools/keystore.properties`, `toolchain/`, `*.jks`, `*.keystore`, or any API keys/cookies.
- **Candid collaboration**: proactively push back on platform limits (Android Accessibility, anti-crawl walls, LLM web-search gaps) or token-burn risks instead of blindly agreeing.
