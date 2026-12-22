package com.faire.catalogs.web_bridge.handlers

import com.faire.api.isBadRequest
import com.faire.api.isInternalServerError
import com.faire.catalogs.web_bridge.jobs.WebBridgeCrawlerStatusJob
import com.faire.catalogs.web_bridge.service.handlers.FirecrawlEventHandler
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlEventType
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebhookMetadata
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
internal class FirecrawlEventHandlerStatusEventTest {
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
    fun `handleEvent publishes a status job without writing to S3 for crawl started events`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-started-id",
            type = "crawl.started",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_STARTED, request)

        assertThat(s3Client.listObjects(BUCKET, "firecrawl/test-crawl-started-id/").objectSummaries).isEmpty()
        assertThat(inMemoryJobs.pendingMessagesForQueue(OUTPUT_QUEUE_URL)).isEmpty()

        val statusPendingMessages = inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)
        assertThat(statusPendingMessages).hasSize(1)

        val publishedStatusJob = gson.fromJson(
            statusPendingMessages.single().message.body(),
            WebBridgeCrawlerStatusJob::class.java,
        )
        with(publishedStatusJob) {
            assertThat(requestId).isEqualTo("test-crawl-started-id")
            assertThat(eventType).isEqualTo("crawl.started")
            assertThat(success).isTrue()
            assertThat(error).isNull()
            assertThat(url).isEqualTo("")
        }
    }

    @Test
    fun `handleEvent publishes a status job with no error for crawl completed events`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-completed-id",
            type = "crawl.completed",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_COMPLETED, request)

        val statusPendingMessages = inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)
        assertThat(statusPendingMessages).hasSize(1)

        val publishedStatusJob = gson.fromJson(
            statusPendingMessages.single().message.body(),
            WebBridgeCrawlerStatusJob::class.java,
        )
        with(publishedStatusJob) {
            assertThat(requestId).isEqualTo("test-crawl-completed-id")
            assertThat(eventType).isEqualTo("crawl.completed")
            assertThat(success).isTrue()
            assertThat(error).isNull()
        }
    }

    @Test
    fun `handleEvent publishes a status job with the error message for crawl failed events`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-failed-id",
            type = "crawl.failed",
            success = false,
            error = "timeout",
            timestamp = "2023-01-01T00:00:00Z",
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_FAILED, request)

        val statusPendingMessages = inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)
        assertThat(statusPendingMessages).hasSize(1)

        val publishedStatusJob = gson.fromJson(
            statusPendingMessages.single().message.body(),
            WebBridgeCrawlerStatusJob::class.java,
        )
        with(publishedStatusJob) {
            assertThat(requestId).isEqualTo("test-crawl-failed-id")
            assertThat(eventType).isEqualTo("crawl.failed")
            assertThat(success).isFalse()
            assertThat(error).isEqualTo("timeout")
        }
    }

    @Test
    fun `handleEvent throws bad request when request id is missing for a status event`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            type = "crawl.started",
            success = true,
        )

        assertThatThrownBy {
            handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_STARTED, request)
        }.isBadRequest("Request ID is required")
    }

    @Test
    fun `handleEvent resolves the url from webhook metadata for status events`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-status-url-id",
            type = "crawl.started",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            metadata = WebhookMetadata(url = "https://status.example.com", key = "test-key"),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_STARTED, request)

        val statusPendingMessages = inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)
        val publishedStatusJob = gson.fromJson(
            statusPendingMessages.single().message.body(),
            WebBridgeCrawlerStatusJob::class.java,
        )
        assertThat(publishedStatusJob.url).isEqualTo("https://status.example.com")
    }

    @Test
    fun `handleEvent publishes to a custom status queue when metadata specifies one`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-status-url-id",
            type = "crawl.started",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            metadata = WebhookMetadata(sqsQueue = "queue_name"),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_STARTED, request)

        assertThat(inMemoryJobs.pendingMessagesForQueue("queue_name")).hasSize(1)
        assertThat(inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)).isEmpty()
    }

    @Test
    fun `handleEvent includes brandToken pipelineType and domain in the status job`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-brand-token-status-id",
            type = "crawl.started",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            metadata = WebhookMetadata(
                url = "https://example.com",
                key = "test-key",
                brandToken = "test-brand-123",
                pipelineType = "catalog-ingestion",
                domain = "example.com",
            ),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_STARTED, request)

        val statusPendingMessages = inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)
        val publishedStatusJob = gson.fromJson(
            statusPendingMessages.single().message.body(),
            WebBridgeCrawlerStatusJob::class.java,
        )
        with(publishedStatusJob) {
            assertThat(brandToken).isEqualTo("test-brand-123")
            assertThat(pipelineType).isEqualTo("catalog-ingestion")
            assertThat(domain).isEqualTo("example.com")
        }
    }

    @Test
    fun `handleEvent throws server error when status job publishing to SQS fails`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-started-id",
            type = "crawl.started",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )
        inMemoryAmazonSqs.failNextBatchSendFirstJob = true

        assertThatThrownBy {
            handler.handleEvent(WebBridgeFirecrawlEventType.CRAWL_STARTED, request)
        }.isInternalServerError("Failed to publish job to SQS")

        assertThat(
            TestErrorAppender.removeLastMessageContaining(
                "Failed to publish WebBridgeCrawlerStatusJob to SQS for request ID: test-crawl-started-id",
            ),
        ).isNotNull()
    }

    @Test
    fun `handleEvent publishes a status job for batch_scrape started events`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-batch-scrape-started-id",
            type = "batch_scrape.started",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
            metadata = WebhookMetadata(
                url = "https://example.com/batch",
                key = "test-key",
                brandToken = "test-brand-batch",
                pipelineType = "batch-ingestion",
                domain = "example.com",
            ),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.BATCH_SCRAPE_STARTED, request)

        val statusPendingMessages = inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)
        assertThat(statusPendingMessages).hasSize(1)

        val publishedStatusJob = gson.fromJson(
            statusPendingMessages.single().message.body(),
            WebBridgeCrawlerStatusJob::class.java,
        )
        with(publishedStatusJob) {
            assertThat(requestId).isEqualTo("test-batch-scrape-started-id")
            assertThat(eventType).isEqualTo("batch_scrape.started")
            assertThat(success).isTrue()
            assertThat(url).isEqualTo("https://example.com/batch")
            assertThat(brandToken).isEqualTo("test-brand-batch")
            assertThat(pipelineType).isEqualTo("batch-ingestion")
            assertThat(domain).isEqualTo("example.com")
        }

        assertThat(s3Client.listObjects(BUCKET, "firecrawl/test-batch-scrape-started-id/").objectSummaries).isEmpty()
    }

    @Test
    fun `handleEvent publishes a status job for batch_scrape completed events`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-batch-scrape-completed-id",
            type = "batch_scrape.completed",
            success = true,
            timestamp = "2023-01-01T10:00:00Z",
            metadata = WebhookMetadata(url = "https://example.com/batch", key = "test-key"),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.BATCH_SCRAPE_COMPLETED, request)

        val statusPendingMessages = inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)
        val publishedStatusJob = gson.fromJson(
            statusPendingMessages.single().message.body(),
            WebBridgeCrawlerStatusJob::class.java,
        )
        with(publishedStatusJob) {
            assertThat(requestId).isEqualTo("test-batch-scrape-completed-id")
            assertThat(eventType).isEqualTo("batch_scrape.completed")
            assertThat(success).isTrue()
            assertThat(timestamp).isEqualTo("2023-01-01T10:00:00Z")
        }
    }

    @Test
    fun `handleEvent publishes a status job with the error message for batch_scrape failed events`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-batch-scrape-failed-id",
            type = "batch_scrape.failed",
            success = false,
            error = "Batch scrape failed due to timeout",
            timestamp = "2023-01-01T00:00:00Z",
            metadata = WebhookMetadata(url = "https://example.com/batch", key = "test-key"),
        )

        handler.handleEvent(WebBridgeFirecrawlEventType.BATCH_SCRAPE_FAILED, request)

        val statusPendingMessages = inMemoryJobs.pendingMessagesForQueue(STATUS_QUEUE_URL)
        val publishedStatusJob = gson.fromJson(
            statusPendingMessages.single().message.body(),
            WebBridgeCrawlerStatusJob::class.java,
        )
        with(publishedStatusJob) {
            assertThat(requestId).isEqualTo("test-batch-scrape-failed-id")
            assertThat(eventType).isEqualTo("batch_scrape.failed")
            assertThat(success).isFalse()
            assertThat(error).isEqualTo("Batch scrape failed due to timeout")
        }
    }
}
