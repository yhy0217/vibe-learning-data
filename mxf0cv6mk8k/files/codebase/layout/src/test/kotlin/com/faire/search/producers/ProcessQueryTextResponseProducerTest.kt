package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProcessQueryTextResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class ProcessQueryTextResponseProducerTest {
    private val processQueryTextResponseCache = mockk<ProcessQueryTextResponseCache>()
    private val producer = ProcessQueryTextResponseProducer(processQueryTextResponseCache)

    @Test
    fun `returns provided response without reading the cache or processing query text`() {
        every {
            processQueryTextResponseCache.processQueryText(any(), any(), any(), any(), any(), any())
        } throws IllegalStateException("query processing should not be called")

        val provided = ProcessQueryTextResponse(rawQueryText = "provided")

        val result = producer.produces(
            query = "query",
            doQuerySpellCheck = true,
            requestId = "request-id",
            referrerType = null,
            inputType = null,
            skipQueryTranslation = false,
            providedProcessQueryTextResponse = provided,
        )

        assertThat(result).isEqualTo(provided)
    }

    @Test
    fun `processes query text when no response is provided`() {
        val computed = ProcessQueryTextResponse(rawQueryText = "computed")
        every {
            processQueryTextResponseCache.processQueryText(
                query = "query",
                requestId = "request-id",
                doQuerySpellCheck = true,
                referrerType = null,
                inputType = null,
                skipQueryTranslation = false,
            )
        } returns computed

        val result = producer.produces(
            query = "query",
            doQuerySpellCheck = true,
            requestId = "request-id",
            referrerType = null,
            inputType = null,
            skipQueryTranslation = false,
            providedProcessQueryTextResponse = null,
        )

        assertThat(result).isEqualTo(computed)
    }
}
