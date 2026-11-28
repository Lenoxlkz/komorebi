# Plugin format

A Komorebi plugin is a **ZIP of kilobytes**, never an APK: no DEX, no third-party native code, no Android install permissions. This page summarizes the manifest reference and the packaging/security rules. The authoritative source is the specification (§7).

## Package layout

```
plugin.zip
├── manifest.json   (required)
├── inject.js       (optional, runs in the isolated world)
├── style.css       (optional)
└── icon.webp       (required, ≤ 512 px)
```

## Manifest reference

### Required fields

| Field | Type | Description |
|---|---|---|
| `id` | string | Stable unique identifier (also the on-disk folder name) |
| `name` | string | Display name |
| `version` | int | Monotonic; update = replace files + `version++` |
| `type` | string | `manga` or `anime` |
| `baseUrl` | string | Site origin |
| `matches` | string[] | URL match patterns; **https only** |
| `icon` | string | Icon file name inside the ZIP (≤ 512 px) |

### Optional fields (each one activates an upper layer)

| Field | Type | Activates |
|---|---|---|
| `lang` | string | Display metadata |
| `thirdPartyCookies` | bool | Third-party cookies inside the session (default: off) |
| `userAgent` | string? | Per-plugin UA override |
| `searchUrl` | string | Native search box using `%s` template |
| `block` | string[] | Domain/suffix blocklist compiled to O(1) hash sets |
| `css` | string | Cosmetic stylesheet file (Level 1) |
| `js` | string | Injection script file, runs in the isolated world (Level 1) |
| `detail` | object | Detail-page detection → native "Save" FAB |
| `checker` | object | Update checking (the only breakable layer, optional) |
| `reader` | object | Page extraction → native reader (Level 2) |
| `video` | object | Video sniffing → native player (Level 2) |
| `prerenderNext` | string | Selector for the next-chapter link to prerender |

### Nested objects

| Object | Fields |
|---|---|
| `detail` | `urlPattern` (regex), `title` (selector), `cover` (selector) |
| `checker` | `mode` (`json` \| `rss` \| `dom`), `listUrl`, `items`, `url`, `title`, plus endpoint/field config for JSON mode |
| `reader` | `images`, `lazyAttr`, `next` |
| `video` | `sniff` (e.g. `[".m3u8"]`), `referer` |

## Example manifest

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

## Rules

1. **Size cap:** 512 KB per ZIP (configurable).
2. **https only:** every entry in `matches` must be https; the bridge whitelist is exactly `matches` — no other origin can call the app.
3. **Isolated world:** `inject.js` runs in the isolated world (androidx.webkit 1.16+); it cannot collide with the page and the page cannot manipulate it.
4. **No native code, no APK:** plugins are data files extracted to `files/plugins/<id>/`.
5. **Checker is optional:** if its rules break, the item degrades to "unverified" and keeps opening (Level 0 intact).
6. **Degradation:** every layer above the pure embed is optional and fails to Level 0 automatically (spec §12).

## Lifecycle (§7.3)

`download ZIP → verify SHA-256 against the repo index → extract to files/plugins/<id>/ → register in Room → enable`

- **Update** = replace files + `version++`; user data is preserved.
- **Disable** = no injection and no checking; data stays intact.
- **Delete** = full cascade: Room rows + plugin files + `ProfileStore.deleteProfile(id)`, always with an exact inventory shown first (§9.4).

## Repository (§7.4)

- `index.json` signed with **ECDSA P-256** (public key embedded in the app); entries are `{id, name, version, type, url, sha256, size}`.
- Verification chain: index signature → per-ZIP SHA-256 → https-only `matches` → size cap.
- Third-party repos can be added by URL; they are explicitly not signed by the official repo and are treated as untrusted input.
