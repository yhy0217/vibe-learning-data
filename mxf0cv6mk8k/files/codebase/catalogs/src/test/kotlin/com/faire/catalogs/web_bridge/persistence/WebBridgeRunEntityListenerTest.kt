package com.faire.catalogs.web_bridge.persistence

import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeRun
import com.faire.catalogs.web_bridge.service.WebBridgeElasticsearchIndexJobPublisher
import com.faire.catalogs.web_bridge.service.WebBridgeRunEntityListener
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.NoopJobPublisher
import com.faire.proto.web_bridge.WebBridgeRun
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostUpdateEvent
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeRunEntityListenerTest {

    private val jobPublisher = NoopJobPublisher()
    private val clock = TestClock()
    private val brandToken = Token.generate<BRAND>()

    private lateinit var listener: WebBridgeRunEntityListener

    @BeforeEach
    fun setUp() {
        val esIndexJobPublisher = WebBridgeElasticsearchIndexJobPublisher(
            jobPublisherProvider = Provider { jobPublisher },
            clockProvider = Provider { clock },
        )
        listener = WebBridgeRunEntityListener(
            esIndexJobPublisher = esIndexJobPublisher,
        )
    }

    @Test
    fun `onPostInsert publishes job when run is COMPLETED`() {
        val event = mockPostInsertEvent(WebBridgeRun.Status.COMPLETED)

        listener.onPostInsert(event)

        val job = jobPublisher.lastPublishedJob<WebBridgeProductSearchIndexUpdateJob>()
        assertThat(job).isNotNull()
        assertThat(job!!.brandToken).isEqualTo(brandToken)
        assertThat(job.updateType).isEqualTo(UpdateType.FULL_SYNC)
    }

    @Test
    fun `onPostInsert does not publish job when run is not COMPLETED`() {
        val event = mockPostInsertEvent(WebBridgeRun.Status.RUNNING)

        listener.onPostInsert(event)

        assertThat(jobPublisher.lastPublishedJob<WebBridgeProductSearchIndexUpdateJob>()).isNull()
    }

    @Test
    fun `onPostInsert ignores non-DbCatalogWebBridgeRun entities`() {
        val event = mockk<PostInsertEvent> {
            every { entity } returns "not a DbCatalogWebBridgeRun"
        }

        listener.onPostInsert(event)

        assertThat(jobPublisher.lastPublishedJob<WebBridgeProductSearchIndexUpdateJob>()).isNull()
    }

    @Test
    fun `onPostUpdate publishes job when status changes to COMPLETED`() {
        val event = mockPostUpdateEvent(
            status = WebBridgeRun.Status.COMPLETED,
            statusChanged = true,
        )

        listener.onPostUpdate(event)

        val job = jobPublisher.lastPublishedJob<WebBridgeProductSearchIndexUpdateJob>()
        assertThat(job).isNotNull()
        assertThat(job!!.brandToken).isEqualTo(brandToken)
        assertThat(job.updateType).isEqualTo(UpdateType.FULL_SYNC)
    }

    @Test
    fun `onPostUpdate does not publish job when status did not change`() {
        val event = mockPostUpdateEvent(
            status = WebBridgeRun.Status.COMPLETED,
            statusChanged = false,
        )

        listener.onPostUpdate(event)

        assertThat(jobPublisher.lastPublishedJob<WebBridgeProductSearchIndexUpdateJob>()).isNull()
    }

    @Test
    fun `onPostUpdate does not publish job when status changes to non-COMPLETED`() {
        val event = mockPostUpdateEvent(
            status = WebBridgeRun.Status.FAILED,
            statusChanged = true,
        )

        listener.onPostUpdate(event)

        assertThat(jobPublisher.lastPublishedJob<WebBridgeProductSearchIndexUpdateJob>()).isNull()
    }

    private fun mockPostInsertEvent(status: WebBridgeRun.Status): PostInsertEvent {
        val dbRun = mockk<DbCatalogWebBridgeRun> {
            every { this@mockk.status } returns status
            every { token } returns mockk { every { id } returns "run_token" }
            every { this@mockk.brandToken } returns this@WebBridgeRunEntityListenerTest.brandToken
        }
        return mockk {
            every { entity } returns dbRun
        }
    }

    private fun mockPostUpdateEvent(
        status: WebBridgeRun.Status,
        statusChanged: Boolean,
    ): PostUpdateEvent {
        val dbRun = mockk<DbCatalogWebBridgeRun> {
            every { this@mockk.status } returns status
            every { token } returns mockk { every { id } returns "run_token" }
            every { this@mockk.brandToken } returns this@WebBridgeRunEntityListenerTest.brandToken
        }
        return mockk {
            every { entity } returns dbRun
            every { persister.propertyNames } returns arrayOf("status", "updatedAt")
            every { oldState } returns arrayOf(
                if (statusChanged) WebBridgeRun.Status.RUNNING else status,
                null,
            )
            every { state } returns arrayOf(status, null)
        }
    }
}
