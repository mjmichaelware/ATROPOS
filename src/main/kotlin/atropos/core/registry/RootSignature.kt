// SPDX-License-Identifier: AGPL-3.0-only
package atropos.core.registry

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * SD12-RP-03. Checks the owner's Ed25519 signature over the manifest root. The private key is
 * the owner's alone and never enters the repository; only the public key ships, once the owner
 * has made one. Verification needs nothing but the root, the signature and that public key.
 */
object RootSignature {
    enum class Status { VALID, INVALID, UNSIGNED, NO_PUBLIC_KEY }

    const val PUBLIC_KEY_RESOURCE = "/atropos/registry/owner-ed25519.pub"

    fun shippedPublicKey(): String? =
        RootSignature::class.java.getResourceAsStream(PUBLIC_KEY_RESOURCE)?.bufferedReader()?.use { it.readText().trim() }?.takeIf { it.isNotEmpty() }

    /** [signatureB64] and [publicKeyB64] are base64; the key is X.509 DER, the message is the root's hex text. */
    fun verify(root: String, signatureB64: String?, publicKeyB64: String?): Status {
        if (signatureB64.isNullOrBlank()) return Status.UNSIGNED
        if (publicKeyB64.isNullOrBlank()) return Status.NO_PUBLIC_KEY
        return runCatching {
            val key = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(Base64.getMimeDecoder().decode(publicKeyB64)))
            val verifier = Signature.getInstance("Ed25519")
            verifier.initVerify(key)
            verifier.update(root.lowercase().toByteArray(Charsets.US_ASCII))
            if (verifier.verify(Base64.getMimeDecoder().decode(signatureB64.trim()))) Status.VALID else Status.INVALID
        }.getOrDefault(Status.INVALID)
    }
}
