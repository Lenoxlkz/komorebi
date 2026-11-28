# Komorebi (provisional name)

**A lightweight manga & anime reader for Android.** Native, reader-first UI — the app opens straight into your local library — backed by an invisible system WebView engine and tiny declarative plugins (KB-sized ZIPs, never APKs).

> 🚧 **Status: F0 in progress.** The Compose shell is in (`main`: single-Activity, bottom nav per §9.1, R8 release builds verified by CI); the web session and the save flow come next. Work is organized in milestones F0–F3 (see the [Roadmap](docs/ROADMAP.md) and the pinned tracker issue).

## Highlights

- **Reader, not browser** — native Compose UI with an instant, offline library. The WebView is an implementation detail you never see as browser chrome.
- **Embed, not scraper** — sites render as-is (their search, login, reader, CDN); plugins only beautify and extract. Maintenance is text (selectors/rules), not compiled code.
- **Graceful degradation** — everything that can break (extraction, checker) is optional and falls back to pure embed, which never breaks.
- **Plugins are data** — kilobyte-sized ZIPs with manifest + sandboxed JS/CSS. No third-party DEX, no native code, no install permissions for plugins.
- **Measured lightness** — hard APK ceiling of 30 MB (estimated real size 12–17 MB), R8 full mode, no native libraries, single universal APK.

## Weight budget (release, R8)

| Component | Approx. |
|---|---|
| Web engine (system WebView, updated via Play) | **0 MB** |
| Compose UI + Material3 + Navigation + Activity | ~3–4 MB |
| Room + WorkManager + DataStore | ~1.5–2 MB |
| Coil 3 (covers + native reader) | ~1 MB |
| Media3 ExoPlayer + HLS + UI (native player) | ~3 MB |
| OkHttp + kotlinx.serialization + androidx.webkit | ~1.5 MB |
| Own code + assets (JS dispatcher, icons) | ~1 MB |
| **Total** | **~12–17 MB ✅** (hard ceiling: 30 MB) |

## Roadmap

| Phase | Scope | Acceptance criterion |
|---|---|---|
| **F0 — Usable reader** | Compose shell + tour + Room + local plugin install + web session + save FAB + basic Home | Save a manga from a site and reopen it from the library offline |
| **F1 — Update checker** | Declarative checker (json/rss/dom) + Updates tab + opt-in notifications | A saved item detects a new chapter in background and it appears in the feed |
| **F2 — Distribution** | Signed plugin repo + full plugin management + in-app app updater | Plugin installed from repo; app update downloaded, verified and installed without leaving the app |
| **F3 — Native + data** | Compose+Coil reader, Media3+HLS player, prerender, backup/restore | Extraction works and falls back to embed; backup restores the library on a clean install |

Details, milestones and tracking issues: [docs/ROADMAP.md](docs/ROADMAP.md).

## Documentation

| Document | Contents |
|---|---|
| [Specification](docs/SPECIFICATION.md) | Canonical product spec: vision, architecture, plugin system, web engine, UX, checker, updater, security |
| [Specification (original, Spanish)](docs/SPECIFICATION.es.md) | The original specification text the project was written in |
| [Plugin format](docs/PLUGIN_FORMAT.md) | Manifest reference and packaging/security rules for plugin authors |
| [Roadmap](docs/ROADMAP.md) | Phases F0–F3, milestones and tracking issues |
| [Decisions](docs/DECISIONS.md) | Decision log: name, license, stack, management model |
| [Contributing](CONTRIBUTING.md) | How we work: branches, commits, issues, spec changes |
| [Security](SECURITY.md) | Security model summary and vulnerability reporting |

## Legal note

Komorebi is an **engine**. Content, sites and their terms of service belong to each site; the official plugin repository hosts no content. Capabilities such as the declarative update checker are documented honestly, including their limits (see spec §15).
