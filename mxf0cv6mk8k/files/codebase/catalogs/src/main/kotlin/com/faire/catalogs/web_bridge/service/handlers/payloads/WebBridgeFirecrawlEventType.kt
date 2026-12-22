package com.faire.catalogs.web_bridge.service.handlers.payloads

/**
 * Enum representing the different types of Firecrawl webhook events.
 * Based on the Firecrawl webhook documentation.
 *
 * Supports both crawl and batch_scrape event types.
 */
enum class WebBridgeFirecrawlEventType(val eventType: String) {
    // Crawl events
    CRAWL_STARTED("crawl.started"),
    CRAWL_COMPLETED("crawl.completed"),
    CRAWL_FAILED("crawl.failed"),
    CRAWL_PAGE("crawl.page"),

    // Batch scrape events
    BATCH_SCRAPE_STARTED("batch_scrape.started"),
    BATCH_SCRAPE_COMPLETED("batch_scrape.completed"),
    BATCH_SCRAPE_FAILED("batch_scrape.failed"),
    BATCH_SCRAPE_PAGE("batch_scrape.page"),
    ;

    companion object {
        /**
         * Parses a string event type and returns the corresponding enum value.
         *
         * @param eventType The event type string from the webhook
         * @return The corresponding enum value, or null if not recognized
         */
        fun of(eventType: String?): WebBridgeFirecrawlEventType? {
            return entries.firstOrNull { it.eventType == eventType }
        }
    }
}
