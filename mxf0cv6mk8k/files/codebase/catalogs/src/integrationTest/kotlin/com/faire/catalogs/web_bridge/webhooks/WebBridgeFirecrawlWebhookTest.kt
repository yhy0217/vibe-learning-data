package com.faire.catalogs.web_bridge.webhooks

import com.faire.api.isUnauthorized
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.catalogs.web_bridge.WebBridgeTestModule
import com.faire.catalogs.web_bridge.handle
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.catalogs.web_bridge.settings.WebBridgeSecretConfigKey
import com.faire.core.jobqueue.amazonsqs.InMemoryJobs
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Minimum-viable integration coverage for the Firecrawl webhook HTTP ingress. The underlying
 * event-processing logic (S3 writes, SQS job publishing, URL resolution, metadata handling) is
 * covered by component tests on [com.faire.catalogs.web_bridge.service.handlers.FirecrawlEventHandler]
 * and [com.faire.catalogs.web_bridge.service.WebBridgeService]; signature validation is covered by unit
 * tests on [com.faire.catalogs.web_bridge.service.signature.FirecrawlWebhookSignatureValidator]. This
 * class only proves the HTTP layer wiring: request/response (de)serialization and the
 * unauthenticated endpoint's signature-based auth boundary.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeFirecrawlWebhookTest {
    @MiskTestModule
    val module: Module = WebBridgeTestModule

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var inMemoryJobs: InMemoryJobs

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    private lateinit var anonymousUser: AnonymousUserTester

    @BeforeEach
    fun setup() {
        anonymousUser = anonymousUserTesterFactory.create()
        TestInfoAppender.reset()
        inMemoryJobs.clearPendingMessages("test_datascience_airflow_web_bridge_crawler_output")

        secretConfigVars.overrideSecret(
            WebBridgeSecretConfigKey.FIRECRAWL_WEBHOOK_SECRET,
            WebBridgeSecretConfigKey.FIRECRAWL_WEBHOOK_SECRET.getTestValue(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle processes a signed request end to end and saves to S3`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-crawl-id",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )

        val response = anonymousUser.handle(request)

        assertThat(response).isNotNull()
        assertThat(
            TestInfoAppender.takeLastMessageContaining("Processing Firecrawl webhook request"),
        ).isNotNull()

        val bucket = "web-bridge-crawler-output-test"
        val keys = s3Client.listObjects(bucket, "firecrawl/test-crawl-id/").objectSummaries.map { it.key }
        assertThat(keys).hasSize(4)

        assertThat(inMemoryJobs.pendingMessagesForQueue("test_datascience_airflow_web_bridge_crawler_output"))
            .hasSize(1)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `handle rejects request with missing signature`() {
        val request = WebBridgeFirecrawlWebhookRequest(
            id = "test-no-signature",
            type = "crawl.page",
            success = true,
            timestamp = "2023-01-01T00:00:00Z",
        )

        assertThatThrownBy {
            anonymousUser.handle(request, signature = null)
        }.isUnauthorized("Missing webhook signature")
    }
}
