package com.faire.payments

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Computes the Stripe webhook signature.
 *
 * Stripe signs the string "{timestamp}.{rawBody}" with HMAC-SHA256, hex encodes the digest,
 * and sends it in the Stripe-Signature header as "t=<timestamp>,v1=<hexDigest>".
 *
 * This is the established signing scheme for vendor webhooks in this repository.
 */
class StripeWebhookSignatureComputer(private val secret: String) {

  fun compute(timestamp: String, rawBody: String): String {
    val signedPayload = "$timestamp.$rawBody"
    val mac = Mac.getInstance(HMAC_ALGORITHM)
    mac.init(SecretKeySpec(secret.toByteArray(), HMAC_ALGORITHM))
    return mac.doFinal(signedPayload.toByteArray()).joinToString("") { "%02x".format(it) }
  }

  /** Constant-time compare. Never compare digests with String.equals. */
  fun matches(expected: String, actual: String): Boolean =
    MessageDigest.isEqual(expected.toByteArray(), actual.toByteArray())

  companion object {
    private const val HMAC_ALGORITHM = "HmacSHA256"
  }
}
