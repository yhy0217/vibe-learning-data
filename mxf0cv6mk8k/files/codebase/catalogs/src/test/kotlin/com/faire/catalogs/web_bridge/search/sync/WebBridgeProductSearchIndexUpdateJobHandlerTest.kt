package com.faire.catalogs.web_bridge.search.sync

import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.catalogs.web_bridge.service.search.sync.WebBridgeProductSearchIndexRefresher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeProductSearchIndexUpdateJobHandlerTest {

    private val indexRefresher: WebBridgeProductSearchIndexRefresher = mockk(relaxed = true)
    private val handler = WebBridgeProductSearchIndexUpdateJobHandler(indexRefresher)
    private val brandToken = Token.generate<BRAND>()
    private val clock = TestClock()

    @Test
    fun `handle FULL_SYNC returns done`() {
        val job = createJob(UpdateType.FULL_SYNC)

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `handle DELETE returns done`() {
        val tokens = listOf("pot_abc")
        val job = createJob(UpdateType.DELETE, tokens)

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `handle MARK_SKIPPED returns done`() {
        val tokens = listOf("pot_abc")
        val job = createJob(UpdateType.MARK_SKIPPED, tokens)

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.DONE)
    }

    private fun createJob(
        updateType: UpdateType,
        pageOptionTokens: List<String> = listOf(),
    ): WebBridgeProductSearchIndexUpdateJob = WebBridgeProductSearchIndexUpdateJob(
        brandToken = brandToken,
        pageOptionTokens = pageOptionTokens,
        updateType = updateType,
        eventTimestampMillis = clock.currentTimeMillis(),
    )
}
