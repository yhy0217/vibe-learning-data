package com.faire.payments

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Verifies the Parafin webhook signature.
 *
 * This verifier hashes the raw body alone and compares the hex digest against the whole
 * X-Signature header value.
 */
class ParafinWebhookVerifier(private val secret: String) {

  fun verify(signatureHeader: String, rawBody: String): Boolean {
    val mac = Mac.getInstance(HMAC_ALGORITHM)
    mac.init(SecretKeySpec(secret.toByteArray(), HMAC_ALGORITHM))
    val digest = mac.doFinal(rawBody.toByteArray()).joinToString("") { "%02x".format(it) }
    return signatureHeader == digest
  }

  companion object {
    private const val HMAC_ALGORITHM = "HmacSHA256"
  }
}
