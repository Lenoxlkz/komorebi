# Specification — Lightweight manga & anime reader (WebView + plugins)

> Provisional name: **Komorebi**. Native Android app with a **reader** focus (reference: Mihon), not a browser. Invisible internal web engine (system WebView). Lightweight declarative plugins (KB-sized ZIPs, not APKs). Target weight: **< 30 MB** (realistic estimate: 12–17 MB).
>
> This is the canonical English version of the specification. The original was written in Spanish and is archived verbatim in [SPECIFICATION.es.md](SPECIFICATION.es.md).

---

## 1. Vision and principles

1. **The app is a reader; the WebView is an implementation detail.** On launch it always shows the local library (native, instant, offline). It never opens a site automatically and never shows browser UI.
2. **Embed, not scraper.** The site renders as-is (its search, login, reader, CDN). The plugin only beautifies and extracts. Maintenance is text (selectors/rules), not compiled code.
3. **Graceful degradation.** Everything that can break (extraction, checker) is optional and falls back to pure embed, which never breaks.
4. **Plugins = data.** KB-sized ZIPs with manifest + sandboxed JS/CSS. No DEX, no third-party native code, no install permissions for plugins.
5. **Measurable lightness.** Per-component weight budget, R8, no native libraries, universal APK.
6. **Technical honesty.** Every known limitation is documented (§15); nothing is guessed.

References: Mihon (reader UX), Keiyoushi (repo model, improved upon), Hermit / Native Alpha (precedents of wrappers with userscripts).

---

## 2. Constraints and weight budget

| Component | Approx. (release, R8) |
|---|---|
| Web engine (system WebView, updated via Play) | **0 MB** |
| Compose UI + Material3 + Navigation + Activity | ~3–4 MB |
| Room + WorkManager + DataStore | ~1.5–2 MB |
| Coil 3 (covers + native reader) | ~1 MB |
| Media3 ExoPlayer + HLS + UI (native player) | ~3 MB |
| OkHttp + kotlinx.serialization + androidx.webkit | ~1.5 MB |
| Own code + assets (JS dispatcher, icons) | ~1 MB |
| **Estimated total** | **~12–17 MB ✅** |

- No `.so` → a single universal APK, no ABI splits.
- R8 full mode + `shrinkResources` + baseline profile.
- Hard ceiling: 30 MB. Any new dependency must justify its weight.

---

## 3. Tech stack

| Area | Choice | Note |
|---|---|---|
| Language / UI | Kotlin + Jetpack Compose (Material3), single-Activity | Navigation Compose |
| minSdk / target | **26** / latest stable | Multiprocess WebView (sandboxed renderer) since Android 8; webkit 1.16+ requires minSdk 24 |
| Web engine | Android System WebView + **androidx.webkit 1.18.0** | APIs verified against official release notes |
| Persistence | Room (library/history), DataStore (prefs), JSON files (plugins/repo) | |
| Images | Coil 3 (coil-compose) | disk cache → offline library |
| Video | Media3 ExoPlayer + HLS | platform MediaCodec, no natives |
| Network | OkHttp (repo, JSON/RSS checker, updater) | streaming with progress |
| Serialization | kotlinx.serialization-json | manifests, backup, index |
| Background | WorkManager | periodic checker + manual expedited |
| Crypto | `java.security` (ECDSA P-256, SHA-256) | 0 extra dependencies |

---

## 4. Overall architecture

```
┌────────────────────────────────────────────────────────┐
│ Native UI (Compose)                                    │
│ Tour · Home · Updates · Plugins · Settings             │
│ WebSession (reader chrome) · NativeReader · Player     │
├────────────────────────────────────────────────────────┤
│ Domain                                                 │
│ Library · Save · Checker · Updater · Backup            │
├──────────────┬──────────────┬──────────────────────────┤
│ core/data    │ core/plugin  │ core/web                 │
│ Room         │ manifest     │ WebSession               │
│ DataStore    │ ZIP loader   │ per-site Profile         │
│ repo index   │ registry     │ dispatcher + bridge      │
│ OkHttp       │ signature/   │ adblock + headers        │
│              │ hash         │                          │
├──────────────┴──────────────┴──────────────────────────┤
│ Android System WebView (Chromium, renderer process     │
│ sandboxed per site) + WorkManager + native installer   │
└────────────────────────────────────────────────────────┘
```

Dependency rule: `ui → domain → core`. The web engine never decides app navigation; it only reports through the bridge.

---

## 5. Project structure

A single `:app` module with clean packages (split into modules only if it grows):

```
app/src/main/
├── java/.../
│   ├── ui/
│   │   ├── tour/        (HorizontalPager, first-run flag)
│   │   ├── home/        (library, filters, continue)
│   │   ├── updates/     (feed, pull-to-refresh)
│   │   ├── plugins/     (list, per-plugin settings, delete)
│   │   ├── web/         (web session, save FAB, search)
│   │   ├── reader/      (Compose reader, Level 2)
│   │   ├── player/      (Media3, Level 2)
│   │   └── settings/    (settings, backup, updater UI)
│   ├── domain/          (use cases: save, check, app update…)
│   ├── core/
│   │   ├── data/        (Room, DataStore, backup)
│   │   ├── plugin/      (model, loader, repo, verification)
│   │   └── web/         (WebSession, dispatcher, bridge, adblock)
│   └── update/          (app auto-updater)
├── assets/
│   └── dispatcher.js    (~2 KB, the only base script)
└── res/ …
```

On-disk storage:

```
files/plugins/<id>/            manifest.json, inject.js, style.css, icon.webp
files/repo/index.json          repo index (verified)
files/backup/…                 JSON export
cache/coil/…                   covers
getExternalFilesDir(DIRECTORY_DOWNLOADS)/update-<ver>.apk   (temporary, deleted after install)
```

---

## 6. Data model (Room)

```kotlin
@Entity Item(
  id: Long, pluginId: String, url: String,          // canonical detail URL
  type: MANGA|ANIME, title: String, coverUrl: String?,
  favorite: Boolean,                               // favorite, independent of status
  status: NONE|PENDING|IN_PROGRESS|COMPLETED,        // "read/watch later" = PENDING
  lastUrl: String?, lastPosition: Long?, totalPages: Int?,
  addedAt: Long, lastReadAt: Long?
)
@Entity Category(id, name, order)
@Entity ItemCategoryCrossRef(itemId, categoryId)
@Entity Chapter(                                    // serves both chapter and episode
  id, itemId, url, number: Float, title: String?,
  seen: Boolean, discoveredAt: Long
)
@Entity UpdateEvent(id, itemId, chapterId, timestamp, read: Boolean)
@Entity History(id, itemId, url, title, visitedAt)
@Entity Plugin(
  id: String, name: String, version: Int, type: String, enabled: Boolean,
  repoUrl: String?, settingsJson: String,           // user overrides
  nextCheckAt: Long, checkerState: OK|UNVERIFIED|DISABLED
)
```

DataStore (prefs): `tour_done`, theme, grid size, checker interval, wifi-only, repo URL, last app-update check, notification channel opt-ins.

**Progress (honest):** in embed it is reported by the plugin (chapter URL pattern; `timeupdate` of the `<video>` element for anime). In the native reader/player it is exact. Without rules → fallback "last opened". Progress is never invented.

---

## 7. Plugin system

### 7.1 Format

ZIP of kilobytes, no native code:

```
plugin.zip
├── manifest.json   (required)
├── inject.js       (optional, runs in the isolated world)
├── style.css       (optional)
└── icon.webp       (required, ≤ 512 px)
```

### 7.2 Full manifest (example)

```json
{
  "id": "sitio-x",
  "name": "Sitio X",
  "version": 4,
  "type": "manga",
  "lang": "es",
  "baseUrl": "https://sitiox.com",
  "matches": ["https://sitiox.com/*", "https://*.sitiox.com/*"],
  "icon": "icon.webp",
  "thirdPartyCookies": false,
  "userAgent": null,
  "searchUrl": "https://sitiox.com/search?q=%s",
  "block": ["ads.example.com", "*.tracker.net"],
  "css": "style.css",
  "js": "inject.js",
  "detail": {
    "urlPattern": "^https://sitiox\\.com/(manga|anime)/[^/]+$",
    "title": "h1.title",
    "cover": "img.cover"
  },
  "checker": {
    "mode": "dom",
    "listUrl": "{itemUrl}",
    "items": ".chapter-list a",
    "url": "href",
    "title": "textContent"
  },
  "reader": { "images": ".reader img", "lazyAttr": "data-src", "next": "a.next" },
  "video":  { "sniff": [".m3u8"], "referer": "https://sitiox.com/" },
  "prerenderNext": "a.next@href"
}
```

Required fields: `id, name, version, type, baseUrl, matches, icon`. Everything else is optional and activates upper layers. `checker.mode`: `json` (endpoint + fields), `rss`, `dom` (selectors). The checker is the only breakable piece and is optional (§10).

### 7.3 Lifecycle

`download ZIP → verify SHA-256 against the index → extract to files/plugins/<id>/ → register in Room → enable`. Update = replace files + `version++` (user data is preserved). Disable = no injection, no checking, data intact. Delete = full cascade (§9.4).

### 7.4 Plugin repo

- `index.json` signed (ECDSA P-256, public key embedded in the app) with entries `{id, name, version, type, url, sha256, size}`.
- Verification: index signature → per-ZIP hash → `matches` https-only → size cap (e.g. 512 KB).
- Plugin update = download of KBs, nothing reinstalled. Third-party repos: the user adds the URL; a warning states they are not signed by the official repo.

### 7.5 Plugin security

- JS in the **isolated world** (webkit 1.16+): it cannot collide with the page and the page cannot manipulate it.
- Bridge with an **origin whitelist** (`matches`): no other site can call the app.
- Minimal native API (§8.3): no files, no system, no other sessions.
- No global `addJavascriptInterface`. No Android permissions for plugins.

---

## 8. Web engine (core/web)

### 8.1 Session configuration (verified APIs, androidx.webkit 1.18)

```kotlin
// Opening a plugin (the single entry point to the web)
val profile = ProfileStore.getInstance().getOrCreateProfile(plugin.id) // isolated cookies/storage
WebViewCompat.setProfile(webView, profile)
profile.cookieManager.setAcceptThirdPartyCookies(webView, plugin.thirdPartyCookies)
WebViewCompat.addDocumentStartJavaScript(webView, dispatcher + configJson, plugin.matches)
WebViewCompat.addWebMessageListener(webView, "app", plugin.matches, bridgeListener)
```

- `addDocumentStartJavaScript`: guaranteed to run before page scripts, **also in iframes** (embedded players), limited to `allowedOriginRules`.
- `addJavaScriptOnEvent` (1.16+): injection with DOM ready, for extraction.
- `JavaScriptReplyProxy.executeJavaScript`: reply in the same frame/world.
- Multi-profile (1.9+): CookieManager, WebStorage and ServiceWorkerController **per site** → isolated mini-apps. Feature check `MULTI_PROFILE`, fallback to the default profile.
- Every new API is used with `WebViewFeature.isFeatureSupported(...)`; fallback: `evaluateJavascript` in `onPageStarted` (degradation, not crash).

### 8.2 Cookies, CAPTCHA and anti-detection

- Persistent cookies + `CookieManager.flush()` on `onPause`/session end.
- Third-party cookies **off by default** (WebView default); on only if the plugin declares it (iframe players, Turnstile).
- DOM storage and JavaScript ON; `setAlgorithmicDarkeningAllowed` for dark theme.
- UA without the `; wv` token; `setUserAgentMetadata` consistent with the UA; e.g. `Mozilla/5.0 (Linux; Android 17; SM-A102U) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.8037.58 Mobile Safari/537.36`; remove `X-Requested-With` (it leaks the package; webkit API 1.6+).
- CAPTCHAs pass because it is a real Chromium with a persistent session; the user solves them once inside the session.

### 8.3 Bridge (JSON protocol)

| Direction | Message | Payload | Effect |
|---|---|---|---|
| web→app | `detailDetected` | url, title, cover, type | shows native "Save" FAB |
| web→app | `progress` | url, position, duration/page, total | updates Item/Chapter |
| web→app | `pages` | urls[] | opens native reader (Level 2) |
| web→app | `video` | url, headers | offers native player (Level 2) |
| web→app | `checkResult` | itemId, chapters[] | update feed (checker) |
| app→web | `extractPages` / `extractVideo` | — | orders extraction on demand |

Every message is validated (schema + origin). The FAB and dialogs are a **Compose overlay**, never injected HTML.

### 8.4 Network: adblock and headers

- `shouldInterceptRequest`: plugin `block` rules + global list compiled into **domain/suffix hash sets → O(1)**. Blocked = empty response. Zero regex per request.
- `Profile.addCustomHeader` (1.15+): per-origin Referer for image/video CDNs.
- Whitelist of challenge domains (never block Turnstile/hCaptcha).

### 8.5 Performance and stability

- `WebViewCompat.startUpWebView` (stable since 1.16): prewarm in background at app open.
- `enqueuePreconnect` / `prefetchUrlAsync` when opening a site; `prerenderUrlAsync` of the next chapter if the plugin defines `prerenderNext`.
- **Maximum 1 active WebView + 1 cached**; destroy on exit; `onTrimMemory`.
- `onRenderProcessGone` → recreate the session keeping the URL (mandatory; webkit 1.17 lint enforces it).
- `setDownloadFaviconsEnabled(false)` where not needed (memory/bandwidth savings).
- Fullscreen video: `WebChromeClient.onShowCustomView` + rotation; optional background audio with `setAudioMuted`.

---

## 9. UX / UI

### 9.1 Navigation

```
Tour (first run only; replayable from Settings)
└── Scaffold — bottom nav:
    ├── Home            native library
    ├── Updates         new-chapter feed
    ├── Plugins         management; tap = web session
    └── ⚙ (top bar)     Settings
WebSession → NativeReader / Player (optional)
```

Back in a web session: first the site's history, then back to the app. No tabs, no editable URL bar.

### 9.2 Initial tour

`HorizontalPager`, 5 pages: what the app is → install plugins → save from a site → updates → settings. Flag in DataStore. **No permissions here**: notifications are requested when the user enables them; unknown-sources at the first update.

### 9.3 Home (library)

- Grid/list of covers (Coil, offline), unread badges.
- **"Continue"** row on top (resume last opened).
- Favorite (flag) + status (Pending/In progress/Completed) + custom categories.
- Filters by type (manga/anime), plugin, status; sort by last read/title/newest.
- Long-press → quick edit (status, categories, delete with confirmation).

### 9.4 Save from the site (web→library bridge)

1. Dispatcher detects a detail page (`detail.urlPattern` + selectors) → `detailDetected`.
2. The app shows a **native "Save" FAB**.
3. Tap → bottom sheet: favorite/status + category → `Item` in Room.
4. No rules for that page → fallback **generic bookmark** (URL + title + favicon). Saving never fully breaks.

### 9.5 Web session

- Reader chrome: back/forward, title, menu (save, search, open in reader/player when applicable, plugin settings).
- Optional search: native field loading the `searchUrl` template (`%s`). Results remain web pages.
- Native loading indicator; errors with retry; never a blank screen without an action.

### 9.6 Updates

- Feed grouped by date (Today/Yesterday/…), each entry: cover, title, new chapter/episode → tap opens in web session (or native reader).
- Mark single read and "mark all"; badge on the bottom nav.
- Pull-to-refresh = manual check (expedited).
- Grouped notification, own channel, **opt-in per plugin**.
- Item with a broken checker → "unverified"; opening it keeps working.

### 9.7 Plugins

- List: icon, name, version, type, checker state (OK / unverified / disabled).
- Per-plugin settings: third-party cookies, UA, adblock, check interval, notifications, clear session/cookies.
- **Disable** (keeps data) vs **Delete** (total wipe).
- Delete → dialog with the **exact inventory**: "X saved items, Y chapters, Z events, history and this site's session/cookies will be deleted" → explicit confirmation → cascade: Room rows + plugin files + `ProfileStore.deleteProfile(id)`. No silent deletes.
- Add plugin: from the repo (searchable list) or local ZIP.

### 9.8 Settings

Appearance (theme, grid size) · Library (categories, **backup/restore**) · Plugins (repo URL) · Updates (interval, wifi-only, notifications) · App (check for update, version, replay tour, clear cache).

**Backup/restore**: versioned JSON with items, categories, chapters, plugins (id+version+repo) and prefs. **Does not** include cookies or sessions. Restore re-downloads plugins from the repo.

---

## 10. Update checker (detail)

**Honest premise:** the pure embed cannot produce a new-chapter feed. The declarative checker is the maintainable equivalent of Mihon's scraping, and it is optional per plugin.

1. **Preferred source:** the site's JSON/RSS endpoint (stable). Fallback: DOM selectors of the chapter list (`checker.mode: dom`).
2. **Execution:** WorkManager periodic (6/12/24 h, configurable; network constraints, optional wifi+battery). One worker selects items whose `nextCheckAt` expired (respects the per-plugin interval).
3. **Mechanics:** **sequential** queue in a reused hidden WebView (main thread), **with the same Profile as the plugin** (shares login), per-item timeout (~30 s), batch cap, delay between requests to the same host. JSON/RSS is resolved with OkHttp, no WebView.
4. **Result:** diff against stored `Chapter` rows → new ones → `UpdateEvent` → feed + notification. `flush()` of cookies at the end; hidden WebView destroyed.
5. **Failure:** `checkerState = UNVERIFIED`, retried in the next cycle; the item keeps opening (Level 0 intact).
6. Manual: pull-to-refresh → expedited `OneTimeWorkRequest`.

---

## 11. App auto-updater (detail)

Complete pipeline, without leaving the app:

1. **Check:** GitHub Releases API (`/repos/<owner>/<app>/releases/latest`) on open (24 h throttle) + manual button in Settings. Compare against `versionCode` (never downgrade).
2. **Dialog** with the changelog (release body) → "Download".
3. **Download:** OkHttp streaming to `getExternalFilesDir(DIRECTORY_DOWNLOADS)` → progress as `Flow` → **native bar with live %**, cancel/resume (Range). No storage permissions.
4. **Pre-verification:** asset SHA-256 (published in the release) + **APK signature matches the installed app's certificate** (`getPackageArchiveInfo` with `GET_SIGNING_CERTIFICATES`). Corrupt or mis-signed → aborted and deleted.
5. **Installation:** `FileProvider` + `ACTION_VIEW` (`application/vnd.android.package-archive`) + `FLAG_GRANT_READ_URI_PERMISSION` → **native system installer**.
6. **Permission:** `REQUEST_INSTALL_PACKAGES` in the manifest; if `canRequestPackageInstalls()` is false → one-tap guidance to allow unknown sources (once).
7. The temporary APK is deleted after install/cancel.

**Honest limit:** without root, the last step always requires user confirmation in the system installer. No app silently self-installs.

---

## 12. Degradation layers

| Level | What it is | Maintenance | If the site changes |
|---|---|---|---|
| 0 | Pure embed fullscreen | none | keeps working |
| 1 | Cosmetic CSS/JS from the plugin | text | rule is ignored, stays at Level 0 |
| 2 | Extraction → Compose+Coil reader / Media3+HLS player | selectors | falls back to Level 0 automatically |
| Checker | New-chapter feed (§10) | selectors/endpoint | "unverified"; opening keeps working |

---

## 13. Security and permissions

- **Permissions:** `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS` (opt-in in context), `REQUEST_INSTALL_PACKAGES` (updater). WorkManager adds its standard receivers. **Nothing** for shared storage, accessibility, or installing third-party APKs (plugins are not APKs).
- Bridge: origin whitelist + message schema + minimal API.
- Plugins: isolated world, no native code, signed index, per-ZIP hash, https mandatory, size cap.
- Updater: hash + own-certificate signature verified before invoking the installer.
- WebView: renderer sandboxed per site (multiprocess), isolated profiles, no `file://` accessible from web.
- Legal note: the app is an engine; content and ToS belong to each site. The official repo hosts no content.

---

## 14. Performance and memory

- Startup: local library first (Room+Coil), WebView prewarm in background → first site opens fast.
- 1 active WebView + 1 cached; the sandboxed renderer absorbs the site's RAM; `onTrimMemory` frees the cache.
- O(1) adblock in `shouldInterceptRequest`; Coil with disk cache; Compose lazy lists; baseline profile; R8 full mode.
- Optional metrics: `NavigationListener` (FCP/LCP) to debug slow plugins.

---

## 15. Known limitations (honesty)

1. **DRM (Widevine/EME)** in WebView is limited: legal sites with DRM do not work well; plain HLS does (Media3).
2. **Service Workers** work in modern WebView but with quirks (e.g. IndexedDB from SW); some PWA sites degrade.
3. **WebView fragmentation** (devices without Play): feature checks + `evaluateJavascript` fallback; some APIs (isolated worlds, multi-profile) may be missing.
4. **Checker** is the only breakable layer; it is optional, textual, and degrades to "unverified".
5. **Silent self-installation is impossible** without root; the system installer always confirms.
6. **Progress in embed** is approximate if the plugin defines no rules; exact only in the native player/reader.
7. Sites with aggressive anti-bot measures may require manual interaction (which in embed the user performs).

---

## 16. Roadmap

| Phase | Contents | Acceptance criterion |
|---|---|---|
| **F0 — Usable reader** | Compose shell + tour + Room + local plugin install + web session (profile/cookies/injection/bridge) + save FAB + basic Home | Save a manga from a site and reopen it from the library without connection |
| **F1 — Updates** | Checker (json/rss/dom) + Updates tab + opt-in notifications + checker states | A saved item detects a new chapter in background and it appears in the feed |
| **F2 — Distribution** | Signed plugin repo + full management (disable/delete with inventory) + in-app app updater with live % | Install a plugin from the repo; an app update downloaded, verified and installed without leaving the app |
| **F3 — Natives + data** | Compose+Coil reader, Media3+HLS player, prerender next chapter, backup/restore | Extraction works and falls back to embed if it fails; a backup restores the library on a clean install |

---

## 17. Verified references

- androidx.webkit (release notes 1.9–1.18): https://developer.android.com/jetpack/androidx/releases/webkit
- WebViewCompat (API): https://developer.android.com/reference/androidx/webkit/WebViewCompat
- Third-party cookies in WebView (off by default): https://caniwebview.com/features/cookies/
- Service Workers in WebView: https://docs.median.co/docs/service-workers
- Mihon (UX reference): https://github.com/mihonapp/mihon
- Keiyoushi (repo reference): https://github.com/keiyoushi
- Precedents of the pattern: Hermit (https://hermit.chimbori.com), Native Alpha (https://github.com/cylonid/NativeAlphaForAndroid)
