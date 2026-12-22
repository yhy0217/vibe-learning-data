package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.apache.commons.codec.binary.Base64
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

/**
 * Validates ShipBob webhook signatures using HMAC-SHA256.
 *
 * ShipBob signs every webhook request with HMAC-SHA256 encryption using the webhook
 * secret key. The signature is provided in the webhook-signature header with format:
 * v1,<base64_signature>
 *
 * The signed payload follows the StandardWebhooks/Svix pattern:
 * {webhook-id}.{webhook-timestamp}.{raw_request_body}
 *
 * Reference: https://developer.shipbob.com/webhooks
 */
@Singleton
@OpenForTesting
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobWebhookSignatureValidator @Inject constructor(
    private val secretConfigVars: SecretConfigVars,
) {

    /**
     * Validates the webhook signature against the raw request body.
     *
     * @param headers The request headers map (case-insensitive lookup)
     * @param requestBody The raw request body as a string
     * @throws unauthorized if signature is missing, malformed, or invalid
     */
    fun validateSignature(headers: Map<String, String>, requestBody: String) {
        val signatureHeader = getHeader(headers, WEBHOOK_SIGNATURE_HEADER)
            ?: throw unauthorized("Missing webhook signature")

        val timestamp = getHeader(headers, WEBHOOK_TIMESTAMP_HEADER)
            ?: throw unauthorized("Missing webhook timestamp")

        val webhookId = getHeader(headers, WEBHOOK_ID_HEADER)
            ?: throw unauthorized("Missing webhook ID")

        val webhookSecret = secretConfigVars.getSecretOrThrow(BackendSecretConfigKey.SHIPBOB_WEBHOOK_SECRET)
            .unsafelyDecode()

        if (webhookSecret.isBlank()) {
            throw unauthorized("Webhook secret not configured")
        }

        // Extract and decode the secret (format: whsec_<base64_secret>)
        val secretBytes = extractSecretBytes(webhookSecret)

        // Parse space-delimited signature entries (format: "v1,sig1 v1,sig2")
        val providedSignatures = signatureHeader.split(" ")
            .mapNotNull { entry ->
                val parts = entry.trim().split(",", limit = 2)
                if (parts.size == 2 && parts[0] == VERSION_PREFIX) {
                    parts[1].trim()
                } else {
                    null
                }
            }

        if (providedSignatures.isEmpty()) {
            throw unauthorized("Invalid signature format")
        }

        val expectedSignature = computeHmacSha256(webhookId, timestamp, requestBody, secretBytes)

        // Try to match against any of the provided signatures
        val isValid = providedSignatures.any { providedSignature ->
            MessageDigest.isEqual(
                providedSignature.toByteArray(Charsets.UTF_8),
                expectedSignature.toByteArray(Charsets.UTF_8),
            )
        }

        if (!isValid) {
            logger.info(
                "Webhook signature validation failed",
                mapOf(
                    "webhookId" to webhookId,
                    "timestamp" to timestamp,
                    "requestBody" to requestBody,
                    "providedSignatures" to providedSignatures.joinToString(", "),
                    "expectedSignature" to expectedSignature,
                ),
            )
            throw unauthorized("Invalid webhook signature")
        }
    }

    /**
     * Extracts and decodes the secret bytes from the webhook secret.
     *
     * The secret format is: whsec_<base64_encoded_secret>
     * This function strips the prefix and base64-decodes the remaining part.
     *
     * @param webhookSecret The raw webhook secret string
     * @return The decoded secret bytes to use as HMAC key
     */
    private fun extractSecretBytes(webhookSecret: String): ByteArray {
        val secretWithoutPrefix = if (webhookSecret.startsWith(SECRET_PREFIX)) {
            webhookSecret.substring(SECRET_PREFIX.length)
        } else {
            webhookSecret
        }
        return Base64.decodeBase64(secretWithoutPrefix)
    }

    /**
     * Computes HMAC-SHA256 signature following StandardWebhooks pattern.
     *
     * Signed payload format: {webhook-id}.{webhook-timestamp}.{request_body}
     *
     * @param webhookId The webhook message ID
     * @param timestamp The webhook timestamp
     * @param requestBody The raw request body
     * @param secretBytes The decoded webhook secret bytes
     * @return Base64-encoded signature string
     */
    private fun computeHmacSha256(
        webhookId: String,
        timestamp: String,
        requestBody: String,
        secretBytes: ByteArray,
    ): String {
        val signedPayload = "$webhookId.$timestamp.$requestBody"
        val secretKey = SecretKeySpec(secretBytes, HMAC_PROTOCOL)
        val mac = Mac.getInstance(HMAC_PROTOCOL).apply { init(secretKey) }
        val hash = mac.doFinal(signedPayload.toByteArray(Charsets.UTF_8))
        return Base64.encodeBase64String(hash)
    }

    /**
     * Gets header value with case-insensitive lookup.
     *
     * @param headers The headers map
     * @param headerName The header name to look up
     * @return The header value or null if not found
     */
    private fun getHeader(headers: Map<String, String>, headerName: String): String? {
        return headers[headerName] ?: headers.entries
            .firstOrNull { it.key.equals(headerName, ignoreCase = true) }
            ?.value
    }

    companion object {
        const val VERSION_PREFIX = "v1"
        const val HMAC_PROTOCOL = "HmacSHA256"
        private const val SECRET_PREFIX = "whsec_"

        private const val WEBHOOK_SIGNATURE_HEADER = "webhook-signature"
        private const val WEBHOOK_TIMESTAMP_HEADER = "webhook-timestamp"
        private const val WEBHOOK_ID_HEADER = "webhook-id"
    }
}
