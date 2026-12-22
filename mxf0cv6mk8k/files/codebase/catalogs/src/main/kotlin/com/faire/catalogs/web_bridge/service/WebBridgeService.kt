package com.faire.catalogs.web_bridge.service

import com.faire.api.ApiException
import com.faire.catalogs.web_bridge.service.handlers.FirecrawlEventHandler
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlEventType
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookResponse
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.WEB_BRIDGE)

@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeService @Inject constructor(
    private val firecrawlEventHandler: FirecrawlEventHandler,
) {
    fun processFirecrawlWebhook(request: WebBridgeFirecrawlWebhookRequest): WebBridgeFirecrawlWebhookResponse {
        logger.info("Processing Firecrawl webhook request with ID: ${request.id}")

        // Validate event type
        val eventType = WebBridgeFirecrawlEventType.of(request.type)
            ?: throw ApiException.badRequest("Unknown event type: ${request.type}")

        // Delegate to the event handler for specific processing
        firecrawlEventHandler.handleEvent(eventType, request)

        logger.info("Successfully processed Firecrawl webhook request with ID: ${request.id}")

        return WebBridgeFirecrawlWebhookResponse()
    }
}
