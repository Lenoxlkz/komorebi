# Decision log

Decisions are recorded once made and never re-litigated silently. Newest entries at the bottom. A decision change means a new entry that supersedes the old one.

| ID | Date | Status | Decision |
|---|---|---|---|
| D-001 | 2026-11-28 | Accepted | Project/repo name: **komorebi** (provisional) |
| D-002 | 2026-11-28 | Accepted | Repository is **public** from day one |
| D-003 | 2026-11-28 | Accepted | Code license: **Apache-2.0** |
| D-004 | 2026-11-28 | Accepted | Documentation language: **English**; original Spanish spec archived verbatim |
| D-005 | 2026-11-28 | Accepted | Work management: GitHub **milestones F0–F3** + labeled issues (no Projects board for now) |
| D-006 | 2026-11-28 | Accepted | First commit is **docs + repo tooling only** (no code); the Android skeleton is tracked as F0 issues |
| D-007 | 2026-11-28 | Accepted | Tech stack confirmed as specified: Kotlin + Compose/Material3, minSdk 26, androidx.webkit 1.18, Room/DataStore, Coil 3, Media3, OkHttp, kotlinx.serialization |

---

### D-001 — Project name: komorebi

**Context:** the specification left the app name open ("provisional name: to be defined"). Candidates considered: `lector-web`, `komorebi`, `manga-visor`, `webtoon-app`.

**Decision:** `komorebi` (Japanese: light filtering through leaves). Elegant, brandable, free as a repo name.

**Consequences:** the name stays provisional; renaming the app later only affects branding, not the repo.

### D-002 — Public repository

**Context:** private would shield the roadmap while the project is in F0; public eases contributions and mirrors the reference projects (Mihon, Keiyoushi).

**Decision:** public from day one.

**Consequences:** no site content may ever ship in this repo or in official plugins; the legal note stays prominent in the README.

### D-003 — License: Apache-2.0

**Context:** permissive license with an explicit patent grant, standard for Android projects.

**Decision:** Apache-2.0 for all code in this repository.

### D-004 — Documentation in English

**Context:** the original specification was written in Spanish.

**Decision:** all repo documentation is written in English; `docs/SPECIFICATION.md` is canonical. The original Spanish text is archived verbatim at `docs/SPECIFICATION.es.md` as the historical source document.

### D-005 — Management via milestones

**Context:** the spec defines four phases (F0–F3) with acceptance criteria (§16).

**Decision:** one GitHub milestone per phase; issues carry phase/area/type/priority labels. A GitHub Projects board is deliberately not used until the team grows.

### D-006 — Standard first commit: docs only

**Context:** three scopes were possible for the first commit (docs only / docs + templates / docs + code skeleton).

**Decision:** the first commit contains the specification set, repo tooling (license, templates, gitignore) and the roadmap wiring. No application code. The Android skeleton lands as the first F0 issues so it starts inside a managed milestone.

### D-007 — Stack confirmation

**Context:** spec §3 fixes the stack; confirmed unchanged at project bootstrap.

**Decision:** Kotlin + Jetpack Compose (Material3, single-Activity, Navigation Compose), minSdk 26, androidx.webkit 1.18.0, Room + DataStore, Coil 3, Media3 ExoPlayer + HLS, OkHttp, kotlinx.serialization, WorkManager, `java.security` for crypto. Any new dependency must justify its weight against the §2 budget.
