# Roadmap — F0 → F3

Work is organized in four phases, each managed as a GitHub **milestone**. Every issue is labeled with its phase (`phase/f0`…`phase/f3`). Current status: **F0 in progress** (Compose shell landed; web session and save flow next).

| Phase | Milestone | Status |
|---|---|---|
| F0 — Usable reader | [F0 — Usable reader](https://github.com/Lenoxlkz/komorebi/milestone/1) | In progress |
| F1 — Update checker | [F1 — Update checker](https://github.com/Lenoxlkz/komorebi/milestone/2) | Pending |
| F2 — Distribution | [F2 — Distribution](https://github.com/Lenoxlkz/komorebi/milestone/3) | Pending |
| F3 — Native + data | [F3 — Native + data](https://github.com/Lenoxlkz/komorebi/milestone/4) | Pending |

---

## F0 — Usable reader

**Scope:** Compose shell + onboarding tour + Room + local plugin install (ZIP) + web session (profile/cookies/injection/bridge) + save FAB + basic Home.

**Acceptance criterion:** save a manga from a site and reopen it from the library without a connection.

- #2 — Bootstrap Android project skeleton
- #3 — CI pipeline — build, lint and APK size report
- #4 — Room schema and DAOs
- #5 — Plugin loader — ZIP → installed plugin
- #6 — Web session core — profile, cookies, injection, bridge listener
- #7 — Dispatcher.js and bridge protocol v1
- #8 — Onboarding tour (5-page HorizontalPager)
- #9 — Home library (basic)
- #10 — Save-from-site flow — FAB + bottom sheet + generic bookmark fallback

## F1 — Update checker

**Scope:** declarative checker (`json` / `rss` / `dom`) + Updates tab + opt-in notifications + checker states.

**Acceptance criterion:** a saved item detects a new chapter in background and it appears in the feed.

- #11 — Checker engine (json / rss / dom)
- #12 — Updates feed UI
- #13 — Notifications (opt-in per plugin, grouped)
- #14 — Checker scheduling and states

## F2 — Distribution

**Scope:** signed plugin repo + full plugin management (disable/delete with exact inventory) + in-app app updater with live progress.

**Acceptance criterion:** a plugin is installed from the repo; an app update is downloaded, verified and installed without leaving the app.

- #15 — Signed plugin repo (index + browser UI)
- #16 — Plugin management — complete (disable/delete with inventory)
- #17 — In-app app updater (GitHub Releases → verified install)

## F3 — Native + data

**Scope:** Compose+Coil native reader, Media3+HLS player, prerender of the next chapter, backup/restore.

**Acceptance criterion:** extraction works and falls back to embed when the site changes; a backup restores the library on a clean install.

- #18 — Native reader (Compose + Coil) with embed fallback
- #19 — Native player (Media3 + HLS) with embed fallback
- #20 — Web engine perf — prewarm, preconnect, prerender
- #21 — Backup / restore
- #22 — Weight budget audit + baseline profile
- #23 — Beta exit: signed installable release (v1.0.0) via GitHub Releases

---

## Degradation contract (applies to every phase)

| Level | What it is | Maintenance | If the site changes |
|---|---|---|---|
| 0 | Pure embed, fullscreen | none | keeps working |
| 1 | Cosmetic CSS/JS from the plugin | text | rule is ignored, stays at Level 0 |
| 2 | Extraction → native Compose+Coil reader / Media3+HLS player | selectors | falls back to Level 0 automatically |
| Checker | New-chapter feed | selectors/endpoint | "unverified"; opening the item keeps working |

## Status: green zone (continuous development)

The beta is complete: all four phases (F0–F3, issues #2–#23) are done, `v1.0.0` ships as a signed installable release, and the project moves to incremental work — new issues, small releases, same gates (spec §2/§14 always on: weight budget, degradation contract, honest docs).
