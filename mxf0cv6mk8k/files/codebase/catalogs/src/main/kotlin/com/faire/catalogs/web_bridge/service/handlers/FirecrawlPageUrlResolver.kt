package com.faire.catalogs.web_bridge.service.handlers

import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest

/**
 * Resolves the crawled page URL for a Firecrawl page event, trying each known location on the
 * request in order of preference. Returns null when none of the locations have a URL.
 */
internal object FirecrawlPageUrlResolver {
    fun resolve(request: WebBridgeFirecrawlWebhookRequest): String? {
        return request.data?.firstOrNull()?.metadata?.url
            ?: request.data?.firstOrNull()?.metadata?.sourceUrl
            ?: request.metadata?.url
    }
}
