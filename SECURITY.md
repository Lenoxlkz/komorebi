# Security Policy

## Reporting a vulnerability

Use GitHub's **private vulnerability reporting** on this repository (Security tab → Report a vulnerability). Do not open public issues for security problems.

The project is in the design phase (pre-release); reports are triaged on `main`.

## Security model (summary)

The full model is specified in §7.5, §11 and §13 of the [specification](docs/SPECIFICATION.md). In short:

- **Bridge:** JSON protocol over `addWebMessageListener`, restricted to the plugin's `matches` origin whitelist; every message validated (schema + origin). Minimal native API — no files, no system access, no other sessions.
- **Plugin sandbox:** JS runs in the isolated world (androidx.webkit 1.16+); plugins are KB-sized ZIPs — no DEX, no native code, no Android permissions; installation never triggers an APK install flow.
- **Plugin repo:** `index.json` signed with ECDSA P-256 (public key embedded in the app); per-ZIP SHA-256 verification; https-only `matches`; size cap 512 KB. Third-party repos are unsigned — treat them as untrusted input.
- **App updater:** asset SHA-256 + APK signing certificate must match the installed app before the system installer is invoked; corrupt or mis-signed files are aborted and deleted.
- **WebView isolation:** one profile per site (isolated cookies/storage), multiprocess sandboxed renderer, no `file://` access from web, third-party cookies off by default.
- **Permissions:** only `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS` (opt-in, in context) and `REQUEST_INSTALL_PACKAGES` (updater). No shared-storage, accessibility, or third-party APK install permissions.

## Scope

Komorebi ships no content; it is an engine. The behavior of third-party sites (and of plugins built for unofficial repos) is outside this project's security surface and must be reported to whoever operates them.
