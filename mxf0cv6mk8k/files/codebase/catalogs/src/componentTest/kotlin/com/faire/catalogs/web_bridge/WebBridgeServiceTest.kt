package com.faire.catalogs.web_bridge

import com.faire.api.isBadRequest
import com.faire.catalogs.web_bridge.jobs.WebBridgeCrawlerStatusJob
import com.faire.catalogs.web_bridge.service.WebBridgeService
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.core.jobqueue.amazonsqs.InMemoryJobs
import com.faire.core.jobqueue.amazonsqs.InMemorySqsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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

@TagProductArea(ProductArea.WEB_BRIDGE)
@DisableInjectorCache
internal class WebBridgeServiceTest {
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
    private lateinit var webBridgeService: WebBridgeService

    @Inject
    private lateinit var inMemoryJobs: InMemoryJobs

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `processFirecrawlWebhook throws bad request for an unknown event type`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-unknown-event-id",
            type = "unknown.event",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )

        assertThatThrownBy {
            webBridgeService.processFirecrawlWebhook(request)
        }.isBadRequest("Unknown event type: unknown.event")
    }

    @Test
    fun `processFirecrawlWebhook delegates to the event handler and returns a response`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-started-id",
            type = "crawl.started",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )

        val response = webBridgeService.processFirecrawlWebhook(request)

        assertThat(response).isNotNull()

        val statusPendingMessages =
            inMemoryJobs.pendingMessagesForQueue("test_datascience_airflow_web_bridge_crawler_status")
        assertThat(statusPendingMessages).hasSize(1)

        val publishedStatusJob = gson.fromJson(
            statusPendingMessages.single().message.body(),
            WebBridgeCrawlerStatusJob::class.java,
        )
        assertThat(publishedStatusJob.requestId).isEqualTo("test-crawl-started-id")
    }
}
