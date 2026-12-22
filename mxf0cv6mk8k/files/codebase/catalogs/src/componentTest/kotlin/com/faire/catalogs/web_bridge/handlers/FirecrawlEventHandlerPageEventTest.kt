package com.faire.catalogs.web_bridge.handlers

import com.faire.api.isBadRequest
import com.faire.api.isInternalServerError
import com.faire.catalogs.web_bridge.jobs.WebBridgeCrawlerOutputJob
import com.faire.catalogs.web_bridge.service.handlers.FirecrawlEventHandler
import com.faire.catalogs.web_bridge.service.handlers.payloads.Data
import com.faire.catalogs.web_bridge.service.handlers.payloads.Environment
import com.faire.catalogs.web_bridge.service.handlers.payloads.PageEventMetadata
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlEventType
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgePageMetadataJson
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebhookMetadata
import com.faire.common.ContentDigest
import com.faire.common.DigestVersion
import com.faire.core.jobqueue.amazonsqs.InMemoryAmazonSqs
import com.faire.core.jobqueue.amazonsqs.InMemoryJobs
import com.faire.core.jobqueue.amazonsqs.InMemorySqsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.core.vendor.amazon.sqs.SqsMessageQueuePublisherModule
import com.faire.persistence.FakeMysqlModule
import com.faire.settings.DefaultSettingsModule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

private const val OUTPUT_QUEUE_URL = "test_datascience_airflow_web_bridge_crawler_output"
private const val STATUS_QUEUE_URL = "test_datascience_airflow_web_bridge_crawler_status"
private const val BUCKET = "web-bridge-crawler-output-test"

@TagProductArea(ProductArea.WEB_BRIDGE)
@DisableInjectorCache
internal class FirecrawlEventHandlerPageEventTest {
    @get:Rule
    val rule = FaireTestRule.Builder()
        .extraModules(
            FakeMysqlModule,
            TestAmazonS3Module,
            InMemorySqsModule,
            SqsMessageQueuePublisherModule(),
            DefaultSettingsModule(),
            FakeAmazonDynamoDbModule(),
        )
        .build()

    @Inject
    private lateinit var handler: FirecrawlEventHandler

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var inMemoryJobs: InMemoryJobs

    @Inject
    private lateinit var inMemoryAmazonSqs: InMemoryAmazonSqs

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `handleEvent saves page content to S3 and publishes the output job`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)

        val prefix = "firecrawl/test-crawl-id/"
        val keys = s3Client.listObjects(BUCKET, prefix).objectSummaries.map { it.key }
        assertThat(keys).hasSize(4)
        assertThat(keys).anyMatch { it.endsWith("/markdown.md") }
        assertThat(keys).anyMatch { it.endsWith("/rawHtml.html") }
        assertThat(keys).anyMatch { it.endsWith("/html.html") }
        assertThat(keys).anyMatch { it.endsWith("/metadata.json") }

        val pendingMessages = inMemoryJobs.pendingMessagesForQueue(OUTPUT_QUEUE_URL)
        assertThat(pendingMessages).hasSize(1)

        val publishedJob = gson.fromJson(
            pendingMessages.single().message.body(),
            WebBridgeCrawlerOutputJob::class.java,
        )
        with(publishedJob) {
            assertThat(requestId).isEqualTo("test-crawl-id")
            assertThat(eventType).isEqualTo("crawl.page")
            assertThat(s3Bucket).isEqualTo("faire-us-east-1-test-web-bridge-crawler-output-test")
            assertThat(s3MarkdownKey).startsWith(prefix)
            assertThat(s3MarkdownKey).endsWith("/markdown.md")
            assertThat(s3RawHtmlKey).endsWith("/rawHtml.html")
            assertThat(s3HtmlKey).endsWith("/html.html")
            assertThat(s3MetadataCsvKey).startsWith(prefix)
            assertThat(s3MetadataCsvKey).endsWith("/metadata.json")
            assertThat(timestamp).isEqualTo("2023-01-01T00:00:00Z")
            assertThat(url).isEqualTo("")
        }

        assertThat(inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)).isEmpty()
    }

    @Test
    fun `handleEvent throws bad request when request id is missing for a page event`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = null,
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )

        assertThatThrownBy {
            handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)
        }.isBadRequest("Request ID is required")
    }

    @Test
    fun `handleEvent throws bad request when request id is blank for a page event`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )

        assertThatThrownBy {
            handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)
        }.isBadRequest("Request ID is required")
    }

    @Test
    fun `handleEvent routes staging environment metadata to the staging bucket and queue`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-staging-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            metadata = WebhookMetadata(
                environment = Environment.ENVIRONMENT_STAGING,
                key = "test-key",
            ),
            data = listOf(
                Data(
                    markdown = "# Test Markdown Content",
                    rawHtml = "<h1>Test HTML Content</h1>",
                    metadata = PageEventMetadata(url = "https://example.com"),
                ),
            ),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)

        val stagingBucket = s3Client.bucketName(BUCKET).replace("-test-", "-staging-")
        val urlHash = contentHash("https://example.com")
        assertThat(s3Client.exists(stagingBucket, "firecrawl/test-crawl-staging-id/$urlHash/markdown.md")).isTrue()
        assertThat(s3Client.exists(stagingBucket, "firecrawl/test-crawl-staging-id/$urlHash/rawHtml.html")).isTrue()

        val pendingMessages = inMemoryJobs.pendingMessagesForQueue("staging_datascience_airflow_web_bridge_crawler_output")
        assertThat(pendingMessages).hasSize(1)

        val publishedJob = gson.fromJson(
            pendingMessages.single().message.body(),
            WebBridgeCrawlerOutputJob::class.java,
        )
        assertThat(publishedJob.s3Bucket).isEqualTo(stagingBucket)
        assertThat(publishedJob.url).isEqualTo("https://example.com")
    }

    @Test
    fun `handleEvent includes brandToken pipelineType and domain in the output job`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-brand-token-output-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    markdown = "# Test Content",
                    rawHtml = "<h1>Test Content</h1>",
                    metadata = PageEventMetadata(url = "https://example.com/page"),
                ),
            ),
            metadata = WebhookMetadata(
                key = "test-key",
                brandToken = "test-brand-456",
                pipelineType = "product-enrichment",
                domain = "shop.example.com",
            ),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)

        val pendingMessages = inMemoryJobs.pendingMessagesForQueue(OUTPUT_QUEUE_URL)
        val publishedJob = gson.fromJson(
            pendingMessages.single().message.body(),
            WebBridgeCrawlerOutputJob::class.java,
        )
        with(publishedJob) {
            assertThat(brandToken).isEqualTo("test-brand-456")
            assertThat(pipelineType).isEqualTo("product-enrichment")
            assertThat(domain).isEqualTo("shop.example.com")
        }
    }

    @Test
    fun `handleEvent includes pageStatusCode in the output job`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-status-code-output-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    markdown = "# Test Content",
                    rawHtml = "<h1>Test Content</h1>",
                    metadata = PageEventMetadata(url = "https://example.com/page", statusCode = 200),
                ),
            ),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)

        val pendingMessages = inMemoryJobs.pendingMessagesForQueue(OUTPUT_QUEUE_URL)
        val publishedJob = gson.fromJson(
            pendingMessages.single().message.body(),
            WebBridgeCrawlerOutputJob::class.java,
        )
        assertThat(publishedJob.pageStatusCode).isEqualTo(200)
    }

    @Test
    fun `handleEvent saves the html field separately from markdown and rawHtml`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-html-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    html = "<h1>Test HTML Content</h1>",
                    metadata = PageEventMetadata(url = "https://example.com"),
                ),
            ),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)

        val urlHash = contentHash("https://example.com")
        assertThat(s3Client.exists(BUCKET, "firecrawl/test-crawl-html-id/$urlHash/html.html")).isTrue()
    }

    @Test
    fun `handleEvent processes batch_scrape page events the same way as crawl page events`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-batch-scrape-id",
            type = "batch_scrape.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    markdown = "# Batch Scrape Content",
                    rawHtml = "<h1>Batch Scrape Raw HTML</h1>",
                    html = "<h1>Batch Scrape Clean HTML</h1>",
                    metadata = PageEventMetadata(url = "https://example.com/batch-page1"),
                ),
            ),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.BATCH_SCRAPE_PAGE, request)

        val urlHash = contentHash("https://example.com/batch-page1")
        val basePath = "firecrawl/test-batch-scrape-id/$urlHash/"
        assertThat(s3Client.exists(BUCKET, "${basePath}markdown.md")).isTrue()
        assertThat(s3Client.exists(BUCKET, "${basePath}rawHtml.html")).isTrue()
        assertThat(s3Client.exists(BUCKET, "${basePath}html.html")).isTrue()

        val pendingMessages = inMemoryJobs.pendingMessagesForQueue(OUTPUT_QUEUE_URL)
        val publishedJob = gson.fromJson(
            pendingMessages.single().message.body(),
            WebBridgeCrawlerOutputJob::class.java,
        )
        assertThat(publishedJob.eventType).isEqualTo("batch_scrape.page")
        assertThat(publishedJob.url).isEqualTo("https://example.com/batch-page1")
    }

    @Test
    fun `handleEvent publishes to a custom output queue when metadata specifies one`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-status-url-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    markdown = "# Page 1 Content",
                    rawHtml = "<h1>Page 1</h1>",
                    metadata = PageEventMetadata(url = "https://example.com/page1"),
                ),
            ),
            metadata = WebhookMetadata(sqsOutputQueue = "output_queue_name"),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)

        val pendingMessages = inMemoryJobs.pendingMessagesForQueue("output_queue_name")
        assertThat(pendingMessages).hasSize(1)
        assertThat(inMemoryJobs.pendingMessagesForQueue(OUTPUT_QUEUE_URL)).isEmpty()
    }

    @Test
    fun `handleEvent isolates multiple page events with the same request id into separate directories`() {
        val requestId = "test-multi-page-crawl"

        val request1 = WebBridgeFirecrawlWebhookRequest(
            id = requestId,
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    markdown = "# Page 1 Content",
                    rawHtml = "<h1>Page 1</h1>",
                    metadata = PageEventMetadata(url = "https://example.com/page1"),
                ),
            ),
        )
        val request2 = WebBridgeFirecrawlWebhookRequest(
            id = requestId,
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:01:00Z",
            data = listOf(
                Data(
                    markdown = "# Page 2 Content",
                    rawHtml = "<h1>Page 2</h1>",
                    metadata = PageEventMetadata(sourceUrl = "https://example.com/page2"),
                ),
            ),
        )
        val request3 = WebBridgeFirecrawlWebhookRequest(
            id = requestId,
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:02:00Z",
            metadata = WebhookMetadata(url = "https://example.com/page3", key = "test-key"),
            data = listOf(Data(markdown = "# Page 3 Content", rawHtml = "<h1>Page 3</h1>")),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request1)
        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request2)
        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request3)

        val url1Hash = contentHash("https://example.com/page1")
        val url2Hash = contentHash("https://example.com/page2")
        val url3Hash = contentHash("https://example.com/page3")

        val keys = s3Client.listObjects(BUCKET, "firecrawl/$requestId/").objectSummaries.map { it.key }
        assertThat(keys).hasSize(12)
        assertThat(keys.filter { it.contains(url1Hash) }).hasSize(4)
        assertThat(keys.filter { it.contains(url2Hash) }).hasSize(4)
        assertThat(keys.filter { it.contains(url3Hash) }).hasSize(4)

        val metadataJson1 = readMetadataJson(requestId, url1Hash)
        assertThat(metadataJson1.originalUrl).isEqualTo("https://example.com/page1")
        val metadataJson2 = readMetadataJson(requestId, url2Hash)
        assertThat(metadataJson2.originalUrl).isEqualTo("https://example.com/page2")
        val metadataJson3 = readMetadataJson(requestId, url3Hash)
        assertThat(metadataJson3.originalUrl).isEqualTo("https://example.com/page3")

        val jobs = inMemoryJobs.pendingMessagesForQueue(OUTPUT_QUEUE_URL)
            .map { gson.fromJson(it.message.body(), WebBridgeCrawlerOutputJob::class.java) }
        assertThat(jobs).hasSize(3)
        assertThat(jobs[0].url).isEqualTo("https://example.com/page1")
        assertThat(jobs[1].url).isEqualTo("https://example.com/page2")
        assertThat(jobs[2].url).isEqualTo("https://example.com/page3")
    }

    @Test
    fun `handleEvent isolates multiple batch_scrape page events with the same request id into separate directories`() {
        val requestId = "test-batch-multi-page-id"

        val request1 = WebBridgeFirecrawlWebhookRequest(
            id = requestId,
            type = "batch_scrape.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    markdown = "# Batch Page 1 Content",
                    rawHtml = "<h1>Batch Page 1</h1>",
                    metadata = PageEventMetadata(url = "https://example.com/batch/page1"),
                ),
            ),
        )
        val request2 = WebBridgeFirecrawlWebhookRequest(
            id = requestId,
            type = "batch_scrape.page",
            success = true,
            timestamp = "2023-01-01T00:01:00Z",
            data = listOf(
                Data(
                    markdown = "# Batch Page 2 Content",
                    rawHtml = "<h1>Batch Page 2</h1>",
                    metadata = PageEventMetadata(url = "https://example.com/batch/page2"),
                ),
            ),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.BATCH_SCRAPE_PAGE, request1)
        handler.handleEvent(WebBridgeFirecrawlEventType.BATCH_SCRAPE_PAGE, request2)

        val url1Hash = contentHash("https://example.com/batch/page1")
        val url2Hash = contentHash("https://example.com/batch/page2")
        assertThat(s3Client.exists(BUCKET, "firecrawl/$requestId/$url1Hash/markdown.md")).isTrue()
        assertThat(s3Client.exists(BUCKET, "firecrawl/$requestId/$url2Hash/markdown.md")).isTrue()

        val jobs = inMemoryJobs.pendingMessagesForQueue(OUTPUT_QUEUE_URL)
            .map { gson.fromJson(it.message.body(), WebBridgeCrawlerOutputJob::class.java) }
        assertThat(jobs).hasSize(2)
        assertThat(jobs).allMatch { it.eventType == "batch_scrape.page" }
        assertThat(jobs[0].url).isEqualTo("https://example.com/batch/page1")
        assertThat(jobs[1].url).isEqualTo("https://example.com/batch/page2")
    }

    @Test
    fun `handleEvent throws server error when output job publishing to SQS fails`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )
        inMemoryAmazonSqs.failNextBatchSendFirstJob = true

        assertThatThrownBy {
            handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)
        }.isInternalServerError("Failed to publish job to SQS")

        val keys = s3Client.listObjects(BUCKET, "firecrawl/test-crawl-id/").objectSummaries.map { it.key }
        assertThat(keys).hasSize(4)

        assertThat(
            TestErrorAppender.removeLastMessageContaining(
                "Failed to publish WebBridgeCrawlerOutputJob to SQS for request ID: test-crawl-id",
            ),
        ).isNotNull()
    }

    @Test
    fun `handleEvent writes a per-page metadata json with full metadata fields`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-metadata-json-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    markdown = "# Test Page",
                    rawHtml = "<h1>Test</h1>",
                    html = "<h1>Test</h1>",
                    metadata = PageEventMetadata(url = "https://example.com/test-page"),
                ),
            ),
            metadata = WebhookMetadata(
                environment = Environment.ENVIRONMENT_PRODUCTION,
                entityToken = "entity_abc123",
                entityType = "PRODUCT",
                pipelineType = "CATALOG_INGESTION",
            ),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)

        val urlHash = contentHash("https://example.com/test-page")
        val metadataJson = readMetadataJson("test-metadata-json-id", urlHash)
        assertThat(metadataJson.originalUrl).isEqualTo("https://example.com/test-page")
        assertThat(metadataJson.requestId).isEqualTo("test-metadata-json-id")
        assertThat(metadataJson.entityToken).isEqualTo("entity_abc123")
        assertThat(metadataJson.entityType).isEqualTo("PRODUCT")
        assertThat(metadataJson.pipelineType).isEqualTo("CATALOG_INGESTION")
    }

    @Test
    fun `handleEvent writes a per-page metadata json with empty fields when metadata is missing`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-empty-metadata-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            data = listOf(
                Data(
                    markdown = "# Test",
                    metadata = PageEventMetadata(url = "https://example.com"),
                ),
            ),
            metadata = null,
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_PAGE, request)

        val urlHash = contentHash("https://example.com")
        val metadataJson = readMetadataJson("test-empty-metadata-id", urlHash)
        assertThat(metadataJson.originalUrl).isEqualTo("https://example.com")
        assertThat(metadataJson.requestId).isEqualTo("test-empty-metadata-id")
        assertThat(metadataJson.entityToken).isEqualTo("")
        assertThat(metadataJson.entityType).isEqualTo("")
        assertThat(metadataJson.pipelineType).isEqualTo("")
    }

    private fun readMetadataJson(requestId: String, urlHash: String): WebBridgePageMetadataJson {
        val json = s3Client.readFile(BUCKET, "firecrawl/$requestId/$urlHash/metadata.json") {
            it.bufferedReader().readText()
        }
        requireNotNull(json) { "Failed to read metadata JSON for $requestId/$urlHash" }
        return gson.fromJson(json, WebBridgePageMetadataJson::class.java)
    }

    private fun contentHash(input: String): String = ContentDigest.hex(input, DigestVersion.SHA_256)
}
