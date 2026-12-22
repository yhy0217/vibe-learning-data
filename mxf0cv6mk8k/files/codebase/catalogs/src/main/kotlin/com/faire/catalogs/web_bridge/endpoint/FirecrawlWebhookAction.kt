package com.faire.catalogs.web_bridge.endpoint

import com.faire.catalogs.web_bridge.service.WebBridgeService
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookResponse
import com.faire.catalogs.web_bridge.service.signature.FirecrawlWebhookSignatureValidator
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.extractors.RawRequestBody
import com.faire.testing.OpenForTesting
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.Post
import misk.web.RequestContentType
import misk.web.RequestHeaders
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class FirecrawlWebhookAction @Inject constructor(
    private val webBridgeService: WebBridgeService,
    private val signatureValidator: FirecrawlWebhookSignatureValidator,
    private val gson: Gson,
) : WebAction {
    @Unauthenticated
    @Post("/api/catalogs/web-bridge/webhooks/v1/firecrawl")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @Suppress("EndpointBodyShouldExtendMessage", "EndpointShouldReturnMessage")
    @DoNotLogRequest
    fun handle(
        @RequestHeaders headers: Headers,
        @RawRequestBody rawBody: String,
    ): WebBridgeFirecrawlWebhookResponse {
        signatureValidator.validateSignature(headers.toMap(), rawBody)
        return webBridgeService.processFirecrawlWebhook(
            gson.fromJson(rawBody, WebBridgeFirecrawlWebhookRequest::class.java),
        )
    }
}
