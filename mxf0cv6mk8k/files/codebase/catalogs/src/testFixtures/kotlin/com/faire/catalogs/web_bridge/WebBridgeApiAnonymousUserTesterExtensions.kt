package com.faire.catalogs.web_bridge

import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.catalogs.web_bridge.endpoint.FirecrawlWebhookAction
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookResponse
import com.faire.catalogs.web_bridge.settings.WebBridgeSecretConfigKey
import com.google.gson.Gson
import okhttp3.Headers
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal fun AnonymousUserTester.handle(
    request: WebBridgeFirecrawlWebhookRequest,
    signature: String? = generateSignature(Gson().toJson(request)),
): WebBridgeFirecrawlWebhookResponse {
    val gson = Gson()
    val rawBody = gson.toJson(request)

    // Build headers with signature if provided
    val headers = if (signature != null) {
        Headers.Builder()
            .add("X-Firecrawl-Signature", signature)
            .build()
    } else {
        Headers.Builder().build()
    }

    return action<FirecrawlWebhookAction>().handle(headers, rawBody)
}

internal fun AnonymousUserTester.generateSignature(requestBody: String): String {
    val secret = WebBridgeSecretConfigKey.FIRECRAWL_WEBHOOK_SECRET.getTestValue()
    val secretKey = SecretKeySpec(secret.toByteArray(), "HmacSHA256")
    val mac = Mac.getInstance("HmacSHA256").apply { init(secretKey) }
    val hash = mac.doFinal(requestBody.toByteArray())
    val hexHash = hash.joinToString("") { "%02x".format(it) }
    return "sha256=$hexHash"
}
