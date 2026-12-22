package com.faire.catalogs.web_bridge.search.sync

import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.web_bridge.WebBridgeModule
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.catalogs.web_bridge.createWebBridgeRun
import com.faire.catalogs.web_bridge.updateWebBridgeRunStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.amazonsqs.InMemorySqsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.web_bridge.WebBridgeRun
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
internal class WebBridgeRunIndexSyncIntegrationTest {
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

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `publishes index update job when run is inserted with COMPLETED status`() {
        serviceEventFixture.createWebBridgeRun(
            brandToken = brandToken,
            status = WebBridgeRun.Status.COMPLETED,
        )

        val jobs = jobPublisher.publishedJobs<WebBridgeProductSearchIndexUpdateJob>()
        assertThat(jobs).hasSize(1)
        with(jobs.single()) {
            assertThat(this.brandToken).isEqualTo(this@WebBridgeRunIndexSyncIntegrationTest.brandToken)
            assertThat(updateType).isEqualTo(UpdateType.FULL_SYNC)
            assertThat(pageOptionTokens).isEmpty()
        }
    }

    @Test
    fun `publishes index update job when run status is updated to COMPLETED`() {
        val event = serviceEventFixture.createWebBridgeRun(
            brandToken = brandToken,
            status = WebBridgeRun.Status.RUNNING,
        )
        assertThat(jobPublisher.publishedJobs<WebBridgeProductSearchIndexUpdateJob>()).isEmpty()

        serviceEventFixture.updateWebBridgeRunStatus(
            token = event.token,
            status = WebBridgeRun.Status.COMPLETED,
        )

        val jobs = jobPublisher.publishedJobs<WebBridgeProductSearchIndexUpdateJob>()
        assertThat(jobs).hasSize(1)
        with(jobs.single()) {
            assertThat(this.brandToken).isEqualTo(this@WebBridgeRunIndexSyncIntegrationTest.brandToken)
            assertThat(updateType).isEqualTo(UpdateType.FULL_SYNC)
        }
    }

    @Test
    fun `does not publish job when run status is not COMPLETED`() {
        serviceEventFixture.createWebBridgeRun(
            brandToken = brandToken,
            status = WebBridgeRun.Status.RUNNING,
        )

        assertThat(jobPublisher.publishedJobs<WebBridgeProductSearchIndexUpdateJob>()).isEmpty()
    }
}
