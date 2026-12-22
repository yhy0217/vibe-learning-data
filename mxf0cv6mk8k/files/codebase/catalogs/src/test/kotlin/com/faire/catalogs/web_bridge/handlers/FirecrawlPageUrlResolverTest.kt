package com.faire.catalogs.web_bridge.handlers

import com.faire.catalogs.web_bridge.service.handlers.FirecrawlPageUrlResolver.resolve
import com.faire.catalogs.web_bridge.service.handlers.payloads.Data
import com.faire.catalogs.web_bridge.service.handlers.payloads.PageEventMetadata
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebhookMetadata
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class FirecrawlPageUrlResolverTest {
    @Test
    fun `resolve prefers data metadata url over all other sources`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "req-1",
            data = listOf(
                Data(
                    metadata = PageEventMetadata(
                        url = "https://data-url.example.com",
                        sourceUrl = "https://data-source-url.example.com",
                    ),
                ),
            ),
            metadata = WebhookMetadata(url = "https://webhook-metadata-url.example.com"),
        )

        assertThat(resolve(request)).isEqualTo("https://data-url.example.com")
    }

    @Test
    fun `resolve falls back to data metadata source_url when url is absent`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "req-1",
            data = listOf(
                Data(
                    metadata = PageEventMetadata(
                        sourceUrl = "https://data-source-url.example.com",
                    ),
                ),
            ),
            metadata = WebhookMetadata(url = "https://webhook-metadata-url.example.com"),
        )

        assertThat(resolve(request)).isEqualTo("https://data-source-url.example.com")
    }

    @Test
    fun `resolve falls back to webhook metadata url when data has no urls`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "req-1",
            data = listOf(Data(markdown = "# Test")),
            metadata = WebhookMetadata(url = "https://webhook-metadata-url.example.com"),
        )

        assertThat(resolve(request)).isEqualTo("https://webhook-metadata-url.example.com")
    }

    @Test
    fun `resolve falls back to webhook metadata url when data is absent`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "req-1",
            data = null,
            metadata = WebhookMetadata(url = "https://webhook-metadata-url.example.com"),
        )

        assertThat(resolve(request)).isEqualTo("https://webhook-metadata-url.example.com")
    }

    @Test
    fun `resolve returns null when no url is present anywhere on the request`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "req-1",
            data = listOf(Data(markdown = "# Test")),
            metadata = null,
        )

        assertThat(resolve(request)).isNull()
    }

    @Test
    fun `resolve only inspects the first data entry`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "req-1",
            data = listOf(
                Data(markdown = "# Page without a url"),
                Data(metadata = PageEventMetadata(url = "https://second-entry.example.com")),
            ),
        )

        assertThat(resolve(request)).isNull()
    }
}
