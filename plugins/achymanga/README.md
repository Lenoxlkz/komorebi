# AchyManga (plugin source, es)

Verified against the real site on 2026-11-30 (home, detail, chapter
`capitulo-1`, search) — including two honest omissions (below).

| Layer | Verified |
|---|---|
| `searchUrl` | `GET /catalogo?q=` — the header form (`action="/catalogo"`, input `name="q"`); "kashita" finds the manga |
| `detail` | `h1` — the first `h1` on the detail page is the title (Tailwind classes are unstable, so no class-based selector); URL shape `/manga/<hash>/<slug>` |
| `checker` (dom) | `a[href*='capitulo-']` — anchor text reads "Capítulo 37" → the default number heuristic; hrefs are RELATIVE (`/manga/…`), which the DOM checker resolves against the page since #24 |
| `prerenderNext` | `link[rel='next']` — the site declares the next chapter in the document head (`<link rel="next" href="…/capitulo-2">`) |

Omitted on purpose (verified limits, not guesses):

- `detail.cover`: the site's own cover renders its server template UNRENDERED
  (`<img src="${c(l.cover_url)}">`) — broken server-side, nothing stable to
  select. The save flow tolerates a missing cover (it ships as `null`).
- `reader`: the chapter reader is a JS lightbox (`img#lightbox-img` with an
  empty `src`, no static page list in the HTML) — not extractable by the
  declarative reader today; it degrades to the embed reader (§12).
