package com.faire.catalogs.web_bridge.persistence

import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.web_bridge.WebBridgeModule
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB_ITEM
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.amazonsqs.InMemorySqsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJobItem
import com.faire.web_bridge.updateWebBridgeImportJobItemStatus
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeImportJobItemIndexSyncIntegrationTest {
    @MiskTestModule
    val module: Module = Modules.combine(
        TestCatalogsRealElasticsearchModule,
        object : KAbstractModule() {
            override fun configure() {
                install(InMemorySqsModule)
                install(WebBridgeModule)
            }
        },
    )

    @Inject private lateinit var serviceEventFixture: ServiceEventFixture
    @Inject private lateinit var jobPublisher: TestJobPublisher

    private val brandToken = Token.generate<BRAND>()
    private val importJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
    private val itemToken = Token.generate<WEB_BRIDGE_IMPORT_JOB_ITEM>()
    private val sourceItemId = "source-item-123"

    @BeforeEach
    fun setup() {
        jobPublisher.clearAllJobs()
        serviceEventFixture.createWebBridgeImportJob(
            token = importJobToken,
            brandToken = brandToken,
        )
        serviceEventFixture.createWebBridgeImportJobItem(
            token = itemToken,
            importJobToken = importJobToken,
            sourceItemId = sourceItemId,
            status = WebBridgeImportJob.Status.IMPORTING,
        )
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `publishes DELETE job when item status is updated to COMPLETED`() {
        serviceEventFixture.updateWebBridgeImportJobItemStatus(
            token = itemToken,
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        val jobs = jobPublisher.publishedJobs<WebBridgeProductSearchIndexUpdateJob>()
        assertThat(jobs).hasSize(1)
        with(jobs.single()) {
            assertThat(this.brandToken).isEqualTo(this@WebBridgeImportJobItemIndexSyncIntegrationTest.brandToken)
            assertThat(updateType).isEqualTo(UpdateType.DELETE)
            assertThat(pageOptionTokens).containsExactly(sourceItemId)
        }
    }

    @Test
    fun `does not publish job when item status changes to non-COMPLETED`() {
        serviceEventFixture.updateWebBridgeImportJobItemStatus(
            token = itemToken,
            status = WebBridgeImportJob.Status.FAILED,
        )

        assertThat(jobPublisher.publishedJobs<WebBridgeProductSearchIndexUpdateJob>()).isEmpty()
    }

    @Test
    fun `does not publish job when import job has not replicated yet`() {
        val orphanItemToken = Token.generate<WEB_BRIDGE_IMPORT_JOB_ITEM>()
        serviceEventFixture.createWebBridgeImportJobItem(
            token = orphanItemToken,
            importJobToken = Token.generate(), // unknown job — no parent exists
            sourceItemId = sourceItemId,
            status = WebBridgeImportJob.Status.IMPORTING,
        )
        jobPublisher.clearAllJobs()

        serviceEventFixture.updateWebBridgeImportJobItemStatus(
            token = orphanItemToken,
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        assertThat(jobPublisher.publishedJobs<WebBridgeProductSearchIndexUpdateJob>()).isEmpty()
    }
}
