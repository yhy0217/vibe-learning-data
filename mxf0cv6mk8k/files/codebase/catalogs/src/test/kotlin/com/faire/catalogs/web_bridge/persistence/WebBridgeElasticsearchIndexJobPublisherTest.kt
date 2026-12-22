package com.faire.catalogs.web_bridge.persistence

import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.catalogs.web_bridge.service.WebBridgeElasticsearchIndexJobPublisher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.NoopJobPublisher
import com.google.inject.Provider
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeElasticsearchIndexJobPublisherTest {

    private val jobPublisher = NoopJobPublisher()
    private val clock = TestClock()
    private val brandToken = Token.generate<BRAND>()

    private lateinit var publisher: WebBridgeElasticsearchIndexJobPublisher

    @BeforeEach
    fun setUp() {
        publisher = WebBridgeElasticsearchIndexJobPublisher(
            jobPublisherProvider = Provider { jobPublisher },
            clockProvider = Provider { clock },
        )
    }

    @Test
    fun `publishes index update job`() {
        publisher.publish(
            brandToken = brandToken,
            pageOptionTokens = listOf("po_token_1", "po_token_2"),
            updateType = UpdateType.DELETE,
        )

        val job = jobPublisher.lastPublishedJob<WebBridgeProductSearchIndexUpdateJob>()
        assertThat(job).isNotNull()
        assertThat(job!!.brandToken).isEqualTo(brandToken)
        assertThat(job.pageOptionTokens).containsExactly("po_token_1", "po_token_2")
        assertThat(job.updateType).isEqualTo(UpdateType.DELETE)
        assertThat(job.eventTimestampMillis).isEqualTo(clock.currentTimeMillis())
    }
}
