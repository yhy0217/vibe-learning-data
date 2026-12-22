package com.faire.vendor.easypost.webhooks

import com.faire.common.SecureComparator
import com.faire.common.fromJson
import com.faire.proto.easypost.EasyPostTrackerEvent
import com.google.gson.Gson
import org.apache.commons.codec.binary.Hex
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val HMAC_PROTOCOL = "HmacSHA256"

internal object EasyPostTrackerWebhookValidator {
    fun isValidSignature(
        body: String,
        signature: String?,
        webhookSecret: String,
    ): Boolean {
        val signatureValue = signature?.substringAfter("=") ?: return false
        val signingKey = SecretKeySpec(webhookSecret.toByteArray(), HMAC_PROTOCOL)
        val mac = Mac.getInstance(HMAC_PROTOCOL).apply { init(signingKey) }
        val computedSignature = Hex.encodeHexString(mac.doFinal(body.toByteArray()))

        return SecureComparator.secureCompare(signatureValue, computedSignature)
    }

    fun getTrackerEvent(
        body: String,
        gson: Gson,
    ): EasyPostTrackerEvent? {
        val eventDescription = gson.fromJson<EasyPostEventDescription>(body)

        return if (eventDescription.description?.startsWith("tracker") == true) {
            gson.fromJson<EasyPostTrackerEvent>(body)
        } else {
            null
        }
    }

    private data class EasyPostEventDescription(
        val description: String?,
    )
}
