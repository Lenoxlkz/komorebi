# Contributing

Thanks for your interest in Komorebi. The project is spec-first: the [specification](docs/SPECIFICATION.md) is the source of truth, and every product-behavior change starts as a documentation change or an issue, never as code-only.

## Ground rules

1. **Spec first.** If a proposal changes product behavior, open an issue referencing the spec section it touches (or propose the spec change directly). Code PRs implement what the spec says.
2. **No content, ever.** This repo and the official plugin repo host no site content. Plugin PRs that embed scraped content, non-https origins or oversized payloads are rejected.
3. **Weight budget.** Any new dependency must justify itself against the §2 budget (hard ceiling 30 MB, target 12–17 MB). No native libraries without an exceptional, documented reason.
4. **Degradation is not optional.** Anything fragile (extraction, checker) must degrade gracefully to Level 0 (pure embed) per spec §12.

## Workflow

1. Pick (or open) an issue inside the right **milestone** (F0–F3) and claim it.
2. Branch from `main`: `feat/<issue-number>-<slug>` or `fix/<issue-number>-<slug>`.
3. Commit with [Conventional Commits](https://www.conventionalcommits.org/) (`feat:`, `fix:`, `docs:`, `chore:`, `refactor:`).
4. Open a PR into `main`, link the issue (`Closes #…`), keep the PR template checklist honest.
5. Squash-merge; branches are deleted on merge.

## Issues and labels

- Templates: **Bug report**, **Feature request**, **Plugin compatibility report**.
- Labels: `phase/f0…f3` (milestone phase), `area/ui|web|plugin|data|checker|updater`, `type/feature|bug|docs|infra`, `priority/high|medium|low`.
- Milestones map 1:1 to roadmap phases (see [ROADMAP.md](docs/ROADMAP.md)).

## Code style

- Kotlin official coding style, enforced with ktlint; Jetpack Compose API guidelines for UI code.
- Single `:app` module with the package tree from spec §5.
- Every androidx.webkit API behind `WebViewFeature.isFeatureSupported(...)` with a working fallback (§8.1, §15.3).

## Plugin contributions

Follow [docs/PLUGIN_FORMAT.md](docs/PLUGIN_FORMAT.md): manifest with required fields, https-only `matches`, ZIP ≤ 512 KB, icon ≤ 512 px, JS in the isolated world. A plugin that only partially works (no checker, no extraction) is fine — the embed layer always works.

## Documentation language

Repository documentation is written in **English**. The original Spanish specification ([docs/SPECIFICATION.es.md](docs/SPECIFICATION.es.md)) is the archived source document; update the English spec first, then mirror the change in the Spanish copy when it is a translation-level change.
