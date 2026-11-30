# MangaKatana (plugin source)

Every selector here was verified against the real site on 2026-11-30 (home,
detail page, chapter page `c199`, search) — nothing ships on guesswork.

| Layer | Verified |
|---|---|
| `searchUrl` | `GET ?search=X&search_by=m_name` — the header form (`f_search`, input `name="search"`); "one piece" → `one-piece.49` first hit |
| `detail` | `h1.heading` (title), `img[alt='[Cover]']` (cover), URL shape `/manga/<slug>.<id>` |
| `checker` (dom) | `.chapters a` — anchor text reads "Chapter 201" → the default number heuristic |
| `reader` | 65× `.wrap_img img` with `data-src` lazy pages on `c199`; `a.nav_button.next` → next chapter |
| `prerenderNext` | `a.nav_button.next` — a plain selector (the dispatcher reads its `href` and absolutizes) |

Not shipped: `style.css` / `inject.js` — the site renders fine as-is; only
verified layers ship (spec §12 degradation).
