package com.faire.catalogs.web_bridge.webhooks

import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlEventType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeFirecrawlEventTypeTest {
    @Test
    fun `of parses valid crawl event types correctly`() {
        assertThat(WebBridgeFirecrawlEventType.of("crawl.started")).isEqualTo(WebBridgeFirecrawlEventType.CRAWL_STARTED)
        assertThat(WebBridgeFirecrawlEventType.of("crawl.completed")).isEqualTo(WebBridgeFirecrawlEventType.CRAWL_COMPLETED)
        assertThat(WebBridgeFirecrawlEventType.of("crawl.failed")).isEqualTo(WebBridgeFirecrawlEventType.CRAWL_FAILED)
        assertThat(WebBridgeFirecrawlEventType.of("crawl.page")).isEqualTo(WebBridgeFirecrawlEventType.CRAWL_PAGE)
    }

    @Test
    fun `of parses valid batch_scrape event types correctly`() {
        assertThat(WebBridgeFirecrawlEventType.of("batch_scrape.started"))
            .isEqualTo(WebBridgeFirecrawlEventType.BATCH_SCRAPE_STARTED)
        assertThat(WebBridgeFirecrawlEventType.of("batch_scrape.completed"))
            .isEqualTo(WebBridgeFirecrawlEventType.BATCH_SCRAPE_COMPLETED)
        assertThat(WebBridgeFirecrawlEventType.of("batch_scrape.failed"))
            .isEqualTo(WebBridgeFirecrawlEventType.BATCH_SCRAPE_FAILED)
        assertThat(WebBridgeFirecrawlEventType.of("batch_scrape.page"))
            .isEqualTo(WebBridgeFirecrawlEventType.BATCH_SCRAPE_PAGE)
    }

    @Test
    fun `of returns null for invalid event types`() {
        assertThat(WebBridgeFirecrawlEventType.of("invalid.event")).isNull()
        assertThat(WebBridgeFirecrawlEventType.of("crawl.unknown")).isNull()
        assertThat(WebBridgeFirecrawlEventType.of("")).isNull()
    }

    @Test
    fun `of returns null for null input`() {
        assertThat(WebBridgeFirecrawlEventType.of(null)).isNull()
    }

    @Test
    fun `enum values have correct event type strings`() {
        // Crawl events
        assertThat(WebBridgeFirecrawlEventType.CRAWL_STARTED.eventType).isEqualTo("crawl.started")
        assertThat(WebBridgeFirecrawlEventType.CRAWL_COMPLETED.eventType).isEqualTo("crawl.completed")
        assertThat(WebBridgeFirecrawlEventType.CRAWL_FAILED.eventType).isEqualTo("crawl.failed")
        assertThat(WebBridgeFirecrawlEventType.CRAWL_PAGE.eventType).isEqualTo("crawl.page")

        // Batch scrape events
        assertThat(WebBridgeFirecrawlEventType.BATCH_SCRAPE_STARTED.eventType).isEqualTo("batch_scrape.started")
        assertThat(WebBridgeFirecrawlEventType.BATCH_SCRAPE_COMPLETED.eventType).isEqualTo("batch_scrape.completed")
        assertThat(WebBridgeFirecrawlEventType.BATCH_SCRAPE_FAILED.eventType).isEqualTo("batch_scrape.failed")
        assertThat(WebBridgeFirecrawlEventType.BATCH_SCRAPE_PAGE.eventType).isEqualTo("batch_scrape.page")
    }
}
