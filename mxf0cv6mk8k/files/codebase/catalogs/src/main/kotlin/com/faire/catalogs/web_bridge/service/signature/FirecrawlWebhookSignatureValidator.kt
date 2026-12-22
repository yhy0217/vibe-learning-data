package com.faire.catalogs.web_bridge.service.signature

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.catalogs.web_bridge.settings.WebBridgeSecretConfigKey
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.apache.commons.codec.binary.Hex
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Validates Firecrawl webhook signatures using HMAC-SHA256.
 *
 * Firecrawl signs every webhook request with HMAC-SHA256 encryption using the account's
 * secret key. The signature is provided in the X-Firecrawl-Signature header with format:
 * sha256=<hex_hash>
 *
 * Reference: https://docs.firecrawl.dev/webhooks/security
 */
@Singleton
@OpenForTesting
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class FirecrawlWebhookSignatureValidator @Inject constructor(
    private val secretConfigVars: SecretConfigVars,
) {

    /**
     * Validates the webhook signature against the raw request body.
     *
     * @param headers The request headers map
     * @param requestBody The raw request body as a string
     * @throws unauthorized if signature is missing, malformed, or invalid
     */
    fun validateSignature(headers: Map<String, String>, requestBody: String) {
        val signature = headers[FIRECRAWL_SIGNATURE_HEADER] ?: headers[FIRECRAWL_SIGNATURE_HEADER.lowercase()]

        if (signature.isNullOrBlank()) {
            throw unauthorized("Missing webhook signature")
        }

        val parts = signature.split("=", limit = 2)
        if (parts.size != 2 || parts[0] != SHA256_PREFIX) {
            throw unauthorized("Invalid signature format")
        }

        val providedHash = parts[1]

        val webhookSecret = secretConfigVars.getSecret(WebBridgeSecretConfigKey.FIRECRAWL_WEBHOOK_SECRET)
            ?.unsafelyDecode()

        if (webhookSecret == null) {
            throw unauthorized("Webhook secret not configured")
        }

        val expectedHash = computeHmacSha256(requestBody, webhookSecret)
        val isValid = MessageDigest.isEqual(
            providedHash.toByteArray(),
            expectedHash.toByteArray(),
        )

        if (!isValid) {
            throw unauthorized("Invalid webhook signature")
        }
    }

    /**
     * Computes HMAC-SHA256 hash of the request body using the webhook secret.
     *
     * @param requestBody The raw request body
     * @param secret The webhook secret key
     * @return Hexadecimal string representation of the hash
     */
    private fun computeHmacSha256(requestBody: String, secret: String): String {
        val secretKey = SecretKeySpec(secret.toByteArray(), HMAC_PROTOCOL)
        val mac = Mac.getInstance(HMAC_PROTOCOL).apply { init(secretKey) }
        val hash = mac.doFinal(requestBody.toByteArray())
        return Hex.encodeHexString(hash)
    }

    companion object {
        const val SHA256_PREFIX = "sha256"
        const val HMAC_PROTOCOL = "HmacSHA256"

        private const val FIRECRAWL_SIGNATURE_HEADER = "X-Firecrawl-Signature"
    }
}
