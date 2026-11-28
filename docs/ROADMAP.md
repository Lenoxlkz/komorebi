# Roadmap — F0 → F3

Work is organized in four phases, each managed as a GitHub **milestone**. Every issue is labeled with its phase (`phase/f0`…`phase/f3`). Current status: **F0 not started** (bootstrap issues open).

| Phase | Milestone | Status |
|---|---|---|
| F0 — Usable reader | <!-- milestone:F0 --> | Pending |
| F1 — Update checker | <!-- milestone:F1 --> | Pending |
| F2 — Distribution | <!-- milestone:F2 --> | Pending |
| F3 — Native + data | <!-- milestone:F3 --> | Pending |

---

## F0 — Usable reader

**Scope:** Compose shell + onboarding tour + Room + local plugin install (ZIP) + web session (profile/cookies/injection/bridge) + save FAB + basic Home.

**Acceptance criterion:** save a manga from a site and reopen it from the library without a connection.

<!-- issues:F0 -->

## F1 — Update checker

**Scope:** declarative checker (`json` / `rss` / `dom`) + Updates tab + opt-in notifications + checker states.

**Acceptance criterion:** a saved item detects a new chapter in background and it appears in the feed.

<!-- issues:F1 -->

## F2 — Distribution

**Scope:** signed plugin repo + full plugin management (disable/delete with exact inventory) + in-app app updater with live progress.

**Acceptance criterion:** a plugin is installed from the repo; an app update is downloaded, verified and installed without leaving the app.

<!-- issues:F2 -->

## F3 — Native + data

**Scope:** Compose+Coil native reader, Media3+HLS player, prerender of the next chapter, backup/restore.

**Acceptance criterion:** extraction works and falls back to embed when the site changes; a backup restores the library on a clean install.

<!-- issues:F3 -->

---

## Degradation contract (applies to every phase)

| Level | What it is | Maintenance | If the site changes |
|---|---|---|---|
| 0 | Pure embed, fullscreen | none | keeps working |
| 1 | Cosmetic CSS/JS from the plugin | text | rule is ignored, stays at Level 0 |
| 2 | Extraction → native Compose+Coil reader / Media3+HLS player | selectors | falls back to Level 0 automatically |
| Checker | New-chapter feed | selectors/endpoint | "unverified"; opening the item keeps working |
