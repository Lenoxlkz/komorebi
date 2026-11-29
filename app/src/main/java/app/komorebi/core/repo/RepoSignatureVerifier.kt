package app.komorebi.core.repo

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * ECDSA P-256 index signature verification (spec §7.4). The maintainer signs
 * `index.json` with Node's crypto (`tools/repo/sign_index.mjs`, DER-encoded
 * ECDSA over SHA-256) and the app verifies with JCA `SHA256withECDSA` —
 * same DER encoding, proven end to end by RepoSignatureVerifierTest's
 * Node-generated vector.
 */
object RepoSignatureVerifier {

    /** Parses a SPKI PEM (`-----BEGIN PUBLIC KEY-----`) into a JCA key. */
    fun publicKey(pem: String): PublicKey {
        val body = pem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\\s".toRegex(), "")
        val decoded = try {
            Base64.getDecoder().decode(body)
        } catch (e: IllegalArgumentException) {
            throw RepoException(RepoError.BAD_PUBLIC_KEY, "the public key PEM is not valid base64")
        }
        return try {
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decoded))
        } catch (e: Exception) {
            throw RepoException(RepoError.BAD_PUBLIC_KEY, "the public key is not a valid EC key")
        }
    }

    /**
     * True when [signatureBase64] (DER ECDSA) validates [bytes] under [key].
     * Any malformed signature or key failure is simply "not verified" — the
     * caller rejects the index, it never crashes on hostile input.
     */
    fun verify(bytes: ByteArray, signatureBase64: String, key: PublicKey): Boolean = try {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initVerify(key)
        signature.update(bytes)
        signature.verify(Base64.getDecoder().decode(signatureBase64))
    } catch (e: Exception) {
        false
    }
}
