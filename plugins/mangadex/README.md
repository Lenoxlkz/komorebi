# MangaDex (plugin source — Level 0 on purpose)

MangaDex answers non-browser clients with an anti-bot edge challenge
(`/edge/challenge?src=…`), so its rendered DOM could NOT be verified from the
sandbox — and unverified selectors would break the Save FAB. Only what is
verifiable ships (spec §12: a plugin that only declares the session is a valid
Level-0 plugin):

| Layer | Status |
|---|---|
| session (embed) | the app's WebView is a real browser: browsing, login and cookies work on-site |
| save | generic bookmark fallback (#10); no `detail` until its selectors are verified |
| checker / reader / search | not shipped — verify on-device first |

Refinement path (on-device, then `version++`): confirm the title element on
`/title/<uuid>` pages and add `detail`; the reader renders pages client-side,
so its DOM must be inspected live in the app's reader fallback view.
