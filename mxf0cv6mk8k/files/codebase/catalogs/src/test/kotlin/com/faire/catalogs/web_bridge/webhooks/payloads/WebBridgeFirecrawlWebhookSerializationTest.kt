package com.faire.catalogs.web_bridge.webhooks.payloads

import com.faire.catalogs.web_bridge.service.handlers.payloads.Data
import com.faire.catalogs.web_bridge.service.handlers.payloads.Environment
import com.faire.catalogs.web_bridge.service.handlers.payloads.PageEventMetadata
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookResponse
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgePageMetadataJson
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebhookMetadata
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeFirecrawlWebhookSerializationTest {
    private val gson = Gson()

    @Test
    fun `serializes and deserializes complete webhook request`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    markdown = "# Test Markdown",
                    rawHtml = "<h1>Test HTML</h1>",
                    metadata = PageEventMetadata(
                        title = "Test Page",
                        url = "https://example.com",
                        sourceUrl = "https://source.example.com",
                        statusCode = 200,
                        creditsUsed = 5,
                    ),
                    warning = "Test warning",
                ),
            ),
            metadata = WebhookMetadata(
                environment = Environment.ENVIRONMENT_PRODUCTION,
                key = "test-key",
                url = "https://metadata.example.com",
            ),
            error = null,
        )

        val json = gson.toJson(request)
        val deserialized = gson.fromJson<WebBridgeFirecrawlWebhookRequest>(json)

        assertThat(deserialized).isEqualTo(request)
        assertThat(deserialized.id).isEqualTo("test-crawl-id")
        assertThat(deserialized.type).isEqualTo("crawl.page")
        assertThat(deserialized.success).isTrue()
        assertThat(deserialized.timestamp).isEqualTo("2023-01-01T00:00:00Z")
        assertThat(deserialized.data).hasSize(1)
        assertThat(deserialized.data?.first()?.markdown).isEqualTo("# Test Markdown")
        assertThat(deserialized.data?.first()?.rawHtml).isEqualTo("<h1>Test HTML</h1>")
        assertThat(deserialized.metadata?.environment).isEqualTo(Environment.ENVIRONMENT_PRODUCTION)
        assertThat(deserialized.metadata?.key).isEqualTo("test-key")
        assertThat(deserialized.error).isNull()
    }

    @Test
    fun `handles JSON with camelCase field names correctly`() {
        val json = """
      {
        "id": "test-id",
        "type": "crawl.page",
        "success": true,
        "timestamp": "2023-01-01T00:00:00Z",
        "data": [
          {
            "markdown": "# Test",
            "rawHtml": "<h1>Test</h1>",
            "metadata": {
              "title": "Test Page",
              "url": "https://example.com",
              "sourceURL": "https://source.example.com",
              "statusCode": 200,
              "creditsUsed": 5,
              "scrapeId": "scrape-123"
            }
          }
        ],
        "metadata": {
          "environment": "ENVIRONMENT_STAGING",
          "key": "test-key",
          "url": "https://metadata.example.com"
        }
      }
        """.trimIndent()

        val deserialized = gson.fromJson<WebBridgeFirecrawlWebhookRequest>(json)

        assertThat(deserialized.id).isEqualTo("test-id")
        assertThat(deserialized.type).isEqualTo("crawl.page")
        assertThat(deserialized.success).isTrue()
        assertThat(deserialized.data).hasSize(1)

        val data = deserialized.data?.first()
        assertThat(data?.markdown).isEqualTo("# Test")
        assertThat(data?.rawHtml).isEqualTo("<h1>Test</h1>")

        val pageMetadata = data?.metadata
        assertThat(pageMetadata?.title).isEqualTo("Test Page")
        assertThat(pageMetadata?.url).isEqualTo("https://example.com")
        assertThat(pageMetadata?.sourceUrl).isEqualTo("https://source.example.com")
        assertThat(pageMetadata?.statusCode).isEqualTo(200)
        assertThat(pageMetadata?.creditsUsed).isEqualTo(5)
        assertThat(pageMetadata?.scrapeId).isEqualTo("scrape-123")

        assertThat(deserialized.metadata?.environment).isEqualTo(Environment.ENVIRONMENT_STAGING)
        assertThat(deserialized.metadata?.key).isEqualTo("test-key")
        assertThat(deserialized.metadata?.url).isEqualTo("https://metadata.example.com")
    }

    @Test
    fun `serializes camelCase field names correctly in JSON output`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-id",
            type = "crawl.page",
            success = true,
            data = listOf(
                Data(
                    markdown = "# Test",
                    rawHtml = "<h1>Test</h1>",
                    metadata = PageEventMetadata(
                        sourceUrl = "https://source.example.com",
                        statusCode = 200,
                        creditsUsed = 5,
                        scrapeId = "scrape-123",
                    ),
                ),
            ),
        )

        val json = gson.toJson(request)

        // Verify that the JSON contains the camelCase field names matching Firecrawl API
        assertThat(json).contains("\"rawHtml\"")
        assertThat(json).contains("\"sourceURL\"")
        assertThat(json).contains("\"statusCode\"")
        assertThat(json).contains("\"creditsUsed\"")
        assertThat(json).contains("\"scrapeId\"")
    }

    @Test
    fun `handles minimal webhook request with only required fields`() {
        val json = """
      {
        "id": "test-id",
        "type": "crawl.started",
        "success": true
      }
        """.trimIndent()

        val deserialized = gson.fromJson<WebBridgeFirecrawlWebhookRequest>(json)

        assertThat(deserialized.id).isEqualTo("test-id")
        assertThat(deserialized.type).isEqualTo("crawl.started")
        assertThat(deserialized.success).isTrue()
        assertThat(deserialized.timestamp).isNull()
        assertThat(deserialized.data).isNull()
        assertThat(deserialized.metadata).isNull()
        assertThat(deserialized.error).isNull()
    }

    @Test
    fun `handles failed webhook request with error message`() {
        val json = """
      {
        "id": "test-failed-id",
        "type": "crawl.failed",
        "success": false,
        "error": "Network timeout occurred",
        "timestamp": "2023-01-01T00:00:00Z"
      }
        """.trimIndent()

        val deserialized = gson.fromJson<WebBridgeFirecrawlWebhookRequest>(json)

        assertThat(deserialized.id).isEqualTo("test-failed-id")
        assertThat(deserialized.type).isEqualTo("crawl.failed")
        assertThat(deserialized.success).isFalse()
        assertThat(deserialized.error).isEqualTo("Network timeout occurred")
        assertThat(deserialized.timestamp).isEqualTo("2023-01-01T00:00:00Z")
    }

    @Test
    fun `handles empty data array`() {
        val json = """
      {
        "id": "test-id",
        "type": "crawl.page",
        "success": true,
        "data": []
      }
        """.trimIndent()

        val deserialized = gson.fromJson<WebBridgeFirecrawlWebhookRequest>(json)

        assertThat(deserialized.id).isEqualTo("test-id")
        assertThat(deserialized.data).isEmpty()
    }

    @Test
    fun `handles multiple data entries`() {
        val json = """
      {
        "id": "test-id",
        "type": "crawl.page",
        "success": true,
        "data": [
          {
            "markdown": "# Page 1",
            "rawHtml": "<h1>Page 1</h1>",
            "metadata": {
              "url": "https://example.com/page1"
            }
          },
          {
            "markdown": "# Page 2",
            "rawHtml": "<h1>Page 2</h1>",
            "metadata": {
              "url": "https://example.com/page2"
            }
          }
        ]
      }
        """.trimIndent()

        val deserialized = gson.fromJson<WebBridgeFirecrawlWebhookRequest>(json)

        assertThat(deserialized.data).hasSize(2)
        assertThat(deserialized.data?.get(0)?.markdown).isEqualTo("# Page 1")
        assertThat(deserialized.data?.get(1)?.markdown).isEqualTo("# Page 2")
        assertThat(deserialized.data?.get(0)?.metadata?.url).isEqualTo("https://example.com/page1")
        assertThat(deserialized.data?.get(1)?.metadata?.url).isEqualTo("https://example.com/page2")
    }

    @Test
    fun `serializes and deserializes webhook response`() {
        val response = WebBridgeFirecrawlWebhookResponse(success = true)

        val json = gson.toJson(response)
        val deserialized = gson.fromJson<WebBridgeFirecrawlWebhookResponse>(json)

        assertThat(deserialized).isEqualTo(response)
        assertThat(deserialized.success).isTrue()
    }

    @Test
    fun `handles unknown fields gracefully for forward compatibility`() {
        // This test ensures we can handle future fields that Firecrawl might add
        val jsonWithUnknownFields = """
      {
        "id": "test-crawl-id",
        "type": "crawl.page",
        "success": true,
        "timestamp": "2023-01-01T00:00:00Z",
        "data": [
          {
            "markdown": "# Test Content",
            "rawHtml": "<h1>Test</h1>",
            "metadata": {
              "title": "Test Page",
              "url": "https://example.com",
              "future_field": "this might be added by Firecrawl later"
            },
            "new_field": "unknown field",
            "experimental_data": {
              "feature_flag": true,
              "version": "2.0"
            }
          }
        ],
        "metadata": {
          "environment": "ENVIRONMENT_PRODUCTION",
          "key": "test-key",
          "url": "https://metadata.example.com",
          "future_webhook_config": {
            "retry_count": 3,
            "timeout_ms": 5000
          }
        },
        "new_top_level_field": "this could be added in future versions",
        "experimental_features": ["feature_a", "feature_b"]
      }
        """.trimIndent()

        // Gson should ignore unknown fields and successfully parse the known ones
        val result = gson.fromJson(jsonWithUnknownFields, WebBridgeFirecrawlWebhookRequest::class.java)

        // Verify that all known fields are properly parsed
        assertThat(result.id).isEqualTo("test-crawl-id")
        assertThat(result.type).isEqualTo("crawl.page")
        assertThat(result.success).isTrue()
        assertThat(result.timestamp).isEqualTo("2023-01-01T00:00:00Z")

        // Verify nested data is properly parsed despite unknown fields
        assertThat(result.data).hasSize(1)
        val data = result.data?.first()
        assertThat(data?.markdown).isEqualTo("# Test Content")
        assertThat(data?.rawHtml).isEqualTo("<h1>Test</h1>")

        // Verify nested metadata is properly parsed despite unknown fields
        val pageMetadata = data?.metadata
        assertThat(pageMetadata?.title).isEqualTo("Test Page")
        assertThat(pageMetadata?.url).isEqualTo("https://example.com")

        // Verify webhook metadata is properly parsed despite unknown fields
        assertThat(result.metadata?.environment).isEqualTo(Environment.ENVIRONMENT_PRODUCTION)
        assertThat(result.metadata?.key).isEqualTo("test-key")
        assertThat(result.metadata?.url).isEqualTo("https://metadata.example.com")
    }

    @Test
    fun `WebBridgePageMetadataJson serializes with snake_case field names`() {
        val metadata = WebBridgePageMetadataJson(
            originalUrl = "https://example.com/page",
            requestId = "req-123",
            entityToken = "entity-abc",
            entityType = "brand",
            pipelineType = "catalog",
            crawlToken = "crawl-xyz",
        )

        val json = gson.toJson(metadata)

        assertThat(json).contains("\"original_url\"")
        assertThat(json).contains("\"request_id\"")
        assertThat(json).contains("\"entity_token\"")
        assertThat(json).contains("\"entity_type\"")
        assertThat(json).contains("\"pipeline_type\"")
        assertThat(json).contains("\"crawl_token\"")
        // Should NOT contain camelCase
        assertThat(json).doesNotContain("\"originalUrl\"")
        assertThat(json).doesNotContain("\"requestId\"")
        assertThat(json).doesNotContain("\"entityToken\"")
        assertThat(json).doesNotContain("\"entityType\"")
        assertThat(json).doesNotContain("\"pipelineType\"")
        assertThat(json).doesNotContain("\"crawlToken\"")
    }

    @Test
    fun `WebBridgePageMetadataJson deserializes from snake_case JSON`() {
        val json = """
            {
                "original_url": "https://example.com/test",
                "request_id": "test-req",
                "entity_token": "test-entity",
                "entity_type": "test-type",
                "pipeline_type": "test-pipeline",
                "crawl_token": "test-crawl"
            }
        """.trimIndent()

        val metadata = gson.fromJson<WebBridgePageMetadataJson>(json)

        assertThat(metadata.originalUrl).isEqualTo("https://example.com/test")
        assertThat(metadata.requestId).isEqualTo("test-req")
        assertThat(metadata.entityToken).isEqualTo("test-entity")
        assertThat(metadata.entityType).isEqualTo("test-type")
        assertThat(metadata.pipelineType).isEqualTo("test-pipeline")
        assertThat(metadata.crawlToken).isEqualTo("test-crawl")
    }

    @Test
    fun `WebBridgePageMetadataJson round-trips correctly`() {
        val original = WebBridgePageMetadataJson(
            originalUrl = "https://example.com/products",
            requestId = "job-456",
            entityToken = "token-xyz",
            entityType = "retailer",
            pipelineType = "default",
            crawlToken = "crawl-456",
        )

        val json = gson.toJson(original)
        val deserialized = gson.fromJson<WebBridgePageMetadataJson>(json)

        assertThat(deserialized).isEqualTo(original)
    }

    @Test
    fun `WebhookMetadata serializes with snake_case field names`() {
        val metadata = WebhookMetadata(
            environment = Environment.ENVIRONMENT_PRODUCTION,
            key = "test-key",
            url = "https://example.com",
            sqsQueue = "test-queue",
            sqsOutputQueue = "test-output-queue",
            brandToken = "brand-123",
            pipelineType = "catalog",
            domain = "example.com",
            runToken = "run-456",
            entityToken = "entity-789",
            entityType = "brand",
            crawlToken = "crawl-abc",
        )

        val json = gson.toJson(metadata)

        assertThat(json).contains("\"sqs_queue\"")
        assertThat(json).contains("\"sqs_output_queue\"")
        assertThat(json).contains("\"brand_token\"")
        assertThat(json).contains("\"pipeline_type\"")
        assertThat(json).contains("\"run_token\"")
        assertThat(json).contains("\"entity_token\"")
        assertThat(json).contains("\"entity_type\"")
        assertThat(json).contains("\"crawl_token\"")
        // Should NOT contain camelCase for annotated fields
        assertThat(json).doesNotContain("\"sqsQueue\"")
        assertThat(json).doesNotContain("\"sqsOutputQueue\"")
        assertThat(json).doesNotContain("\"brandToken\"")
        assertThat(json).doesNotContain("\"pipelineType\"")
        assertThat(json).doesNotContain("\"runToken\"")
        assertThat(json).doesNotContain("\"entityToken\"")
        assertThat(json).doesNotContain("\"entityType\"")
        assertThat(json).doesNotContain("\"crawlToken\"")
    }

    @Test
    fun `WebhookMetadata deserializes from snake_case JSON`() {
        val json = """
            {
                "environment": "ENVIRONMENT_STAGING",
                "key": "webhook-key",
                "url": "https://test.example.com",
                "sqs_queue": "my-queue",
                "sqs_output_queue": "my-output-queue",
                "brand_token": "brand-xyz",
                "pipeline_type": "web_bridge",
                "domain": "test.com",
                "run_token": "run-123",
                "entity_token": "entity-456",
                "entity_type": "retailer",
                "crawl_token": "crawl-789"
            }
        """.trimIndent()

        val metadata = gson.fromJson<WebhookMetadata>(json)

        assertThat(metadata.environment).isEqualTo(Environment.ENVIRONMENT_STAGING)
        assertThat(metadata.key).isEqualTo("webhook-key")
        assertThat(metadata.url).isEqualTo("https://test.example.com")
        assertThat(metadata.sqsQueue).isEqualTo("my-queue")
        assertThat(metadata.sqsOutputQueue).isEqualTo("my-output-queue")
        assertThat(metadata.brandToken).isEqualTo("brand-xyz")
        assertThat(metadata.pipelineType).isEqualTo("web_bridge")
        assertThat(metadata.domain).isEqualTo("test.com")
        assertThat(metadata.runToken).isEqualTo("run-123")
        assertThat(metadata.entityToken).isEqualTo("entity-456")
        assertThat(metadata.entityType).isEqualTo("retailer")
        assertThat(metadata.crawlToken).isEqualTo("crawl-789")
    }

    @Test
    fun `WebhookMetadata round-trips correctly`() {
        val original = WebhookMetadata(
            environment = Environment.ENVIRONMENT_PRODUCTION,
            key = "round-trip-key",
            url = "https://roundtrip.example.com",
            sqsQueue = "rt-queue",
            sqsOutputQueue = "rt-output-queue",
            brandToken = "rt-brand",
            pipelineType = "rt-pipeline",
            domain = "roundtrip.com",
            runToken = "rt-run",
            entityToken = "rt-entity",
            entityType = "rt-type",
            crawlToken = "rt-crawl",
        )

        val json = gson.toJson(original)
        val deserialized = gson.fromJson<WebhookMetadata>(json)

        assertThat(deserialized).isEqualTo(original)
    }
}
