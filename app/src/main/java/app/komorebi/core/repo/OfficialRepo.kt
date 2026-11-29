package app.komorebi.core.repo

/**
 * The official signed plugin repo (spec §7.4). The maintainer publishes
 * `index.json` + `index.json.sig` + plugin ZIPs under [INDEX_URL] (GitHub
 * Pages of this repository — the same place the app auto-updater reads
 * releases from). The app pins the ECDSA P-256 public key: an index signed
 * by anything else is rejected, which is what makes the repo trustworthy.
 *
 * The signing key pair lives in `tools/repo/` (the private half is
 * gitignored — it never ships and must be backed up by the maintainer).
 */
object OfficialRepo {
    const val INDEX_URL = "https://lenoxlkz.github.io/komorebi/repo/"

    /** SPKI PEM embedded at build time; verified by RepoSignatureVerifierTest. */
    const val PUBLIC_KEY_PEM: String = """-----BEGIN PUBLIC KEY-----
MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE+WCtSU8RP6WFEnhlBjoL8O5Kn287
UUE2l7JMn+U8tVnx58XLdfW5dYQxN9cz8FYCFKwbPnrkIuouCrEasYH83w==
-----END PUBLIC KEY-----"""
}
