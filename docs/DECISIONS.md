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
| D-008 | 2026-11-28 | Accepted | Skeleton toolchain: AGP 9.5.3 + Gradle 9.6 with built-in Kotlin (KGP 2.4.21 via compose plugin); compileSdk/targetSdk 37; namespace/applicationId `app.komorebi` |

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

### D-008 — Skeleton toolchain (AGP 9.5.3 with built-in Kotlin)

**Context:** issues #2/#3 bootstrap the Gradle project on 2026-11-28. First attempt pinned AGP 8.13.2 (proven 8.x DSL), but the AAR metadata of the current stable AndroidX stack (Compose BOM 2026.11.01 / material3 1.5.0, navigation-compose 2.10.2, compose animation 1.13.0) declares a minimum AGP of 9.1.0, so AGP 8.13 cannot consume it. Verified from the official migration guide: AGP 9.0+ ships built-in Kotlin by default (`org.jetbrains.kotlin.android` must NOT be applied), AGP 9.0–9.5 runtime-depends on KGP ≥ 2.2.10 (default 2.2.10, aligned up automatically when another Kotlin Gradle plugin declares a higher version), and AGP 9.5 supports up to API 37. Latest stable platform: Android 17 = API 37.

**Decision:** build on **AGP 9.5.3 + Gradle 9.6.0 + built-in Kotlin**. Only two Kotlin-related plugins stay in the catalog: `org.jetbrains.kotlin.plugin.compose:2.4.21` (adds the Compose compiler and automatically aligns the built-in KGP to 2.4.21) and ktlint 14.2.0. `jvmTarget` is left to its default (mirrors `compileOptions` = 17). `compileSdk = 37.2` (extension minor level 2 — the AAR metadata of compose 1.13 / BOM 2026.11.01 requires ≥ 37.1, AGP recommends 37.2), `targetSdk = 37` (Android 17 base API, spec §3: target = latest stable). Namespace and applicationId: `app.komorebi`. R8 full mode + resource shrinking in release.

**Consequences:** the skeleton sits on the 2026 standard toolchain from day one instead of accumulating an upgrade debt; AGP 10 (removing opt-outs) and AGP 9.6+ (KGP default 2.4.20) are non-events for this project. ktlint compatibility with the built-in Kotlin source sets is verified by CI (#3).

### D-009 — Hand-written startup baseline profile (no macrobenchmark yet)

**Context:** spec §2/§14 demand a baseline profile; real generation needs a macrobenchmark module plus a device or emulator — none exists in this sandbox.

**Decision:** ship a hand-written cold-start profile (`app/src/main/baseline-prof.txt`) covering Application → MainActivity → Compose shell → library render → WebView prewarm, plus `androidx.profileinstaller` to install it on device. Rules that don't resolve are skipped by ART, so the file can only add speed. Macrobenchmark refinement is future work.

### D-010 — Beta keystore committed + release pipeline on tags

**Context:** releases must be signed with a *stable* key: the in-app updater (#17) compares signing certificates between installed and downloaded APK, and the CI artifact was an unsigned APK inside a zip — Android's installer rejected it as an invalid package.

**Decision:** generate a self-signed beta keystore and **commit it** (`release/komorebi-beta.keystore`, passwords in `app/build.gradle.kts`) so signature continuity survives CI-only secrets and recycled sandboxes alike. CI publishes on `v*` tags: signed `assembleRelease` → GitHub Release with `komorebi-<version>.apk` + `.sha256` attached directly — no zip, installable.

**Consequences:** anyone can sign a build of this beta as "official" — acceptable for a beta; rotate the key before any production-grade distribution.
