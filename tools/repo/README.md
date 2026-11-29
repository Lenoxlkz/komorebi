# Official plugin repo tooling (spec §7.4, issue #15)

The app trusts exactly one thing: the **ECDSA P-256 public key** embedded in
`app/src/main/java/app/komorebi/core/repo/OfficialRepo.kt`. Everything it
downloads from the repo is verified against it:

```
index.json (raw bytes) --signature--> index.json.sig     must verify with the pinned key
       ↓ parse (strict: https-only URLs, 64-hex sha256, positive versions)
each entry ZIP -------size + sha256---> index entry        512 KB cap, byte-exact hash
       ↓ install (PluginInstaller: manifest `matches` https-only, zip-slip safe)
files/plugins/<id>/ + Room register                    update = replace, data preserved
```

## Maintainer workflow

```bash
# 1. One-time: generate the signing key pair
node tools/repo/gen_keys.mjs
#    → tools/repo/private.pem (gitignored — BACK IT UP, losing it means
#      rebuilding trust in the app with a new key) and tools/repo/public.pem.
#    → Paste the PEM into OfficialRepo.PUBLIC_KEY_PEM before releasing an app
#      that pins it.

# 2. Drop signed plugin ZIPs (built from §7.1 layout) into repo/plugins/

# 3. Build the index (reads manifest.json out of each ZIP via unzip)
node tools/repo/build_index.mjs            # optional arg: repo base URL

# 4. Sign and publish
node tools/repo/sign_index.mjs
# → publish repo/index.json, repo/index.json.sig and repo/plugins/*.zip
#   to https://lenoxlkz.github.io/komorebi/repo/ (GitHub Pages of this repo).
```

Node's `crypto.sign("sha256", …)` emits the same DER-encoded ECDSA signature
that Java's `SHA256withECDSA` verifies — `RepoSignatureVerifierTest` pins a
Node-generated vector so this cross-implementation contract can never drift.

## Third-party repos

Users may point the app at another https index (Settings → Repositorio).
The app warns they are **not signed by the official repo**; ZIP sha256/size
verification still applies (it comes from that repo's own signed-or-not
index), which is exactly the honesty the spec asks for (§7.4).
