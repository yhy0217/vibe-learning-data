package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.common.fromJson
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.secret_config_vars.ShopIntegrationImpersonationSecretConfigKey
import com.google.gson.Gson
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.MacAlgorithm
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

private const val HMAC_SHA256 = "HmacSHA256"

/** RFC 7518 §3.2: an HS256 key must be at least as long as the hash output. */
private const val MIN_KEY_LENGTH_BYTES = 32

@Singleton
internal class ImpersonationSigningKeys @Inject internal constructor(
    secretConfigVars: SecretConfigVars,
    gson: Gson,
) {
    /**
     * Sign and verify with this algorithm explicitly. jjwt otherwise infers HS384/HS512 from key
     * length, so longer configured key material would silently emit non-HS256 tokens.
     */
    val algorithm: MacAlgorithm = Jwts.SIG.HS256

    /** Key used to sign new tokens: the first entry of the configured array. */
    val current: SecretKey

    /** Every configured key, in order, accepted when verifying during a rotation overlap. */
    val verificationKeys: List<SecretKey>

    init {
        val rawSecret = secretConfigVars.getSecretOrThrow(
            ShopIntegrationImpersonationSecretConfigKey.SHOPIFY_IMPERSONATION_SIGNING_KEY,
        ).unsafelyDecode()
        // Nullable element type: gson happily deserializes a JSON `null` entry past Kotlin's
        // non-null types, so a null has to be handled rather than assumed away.
        val keyMaterial: List<String?> =
            if (rawSecret.isBlank()) listOf() else gson.fromJson(rawSecret) ?: listOf()
        if (keyMaterial.isEmpty()) {
            throw IllegalStateException(
                "SHOPIFY_IMPERSONATION_SIGNING_KEY must contain at least one non-empty signing key",
            )
        }
        // Every entry is validated rather than compacted: dropping a blank entry would promote a
        // previous key to `current` and keep signing with a retired secret.
        val secretKeys = keyMaterial.mapIndexed { index, material ->
            val keyBytes = material.orEmpty().toByteArray()
            if (keyBytes.size < MIN_KEY_LENGTH_BYTES) {
                throw IllegalStateException(
                    "SHOPIFY_IMPERSONATION_SIGNING_KEY entry $index must be at least " +
                        "$MIN_KEY_LENGTH_BYTES bytes for HS256",
                )
            }
            SecretKeySpec(keyBytes, HMAC_SHA256)
        }
        current = secretKeys.first()
        verificationKeys = secretKeys
    }
}
