package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.WriteModeAdjudicator
import com.faire.search.FakeBrandProductTypeaheadTrieServiceClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageTrieWarmupTest {
    private val serviceClient = FakeBrandProductTypeaheadTrieServiceClient()
    private val writeMode = mockk<WriteModeAdjudicator>()
    private val requestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val brandToken = Token.generate<BRAND>()
    private val tasks = ConcurrentLinkedQueue<Runnable>()

    init {
        every { writeMode.isReadOnly() } returns false
        every { requestInformation.getIfInScope() } returns null
    }

    private fun warmer(executor: Executor = Executor { tasks.add(it) }): BrandPageTrieWarmup {
        return BrandPageTrieWarmup(serviceClient.createClient(), writeMode, requestInformation, executor)
    }

    @Test
    fun `null page enqueues page one without running Search on the caller thread`() {
        warmer().maybePublish(brandToken, pageNumber = null)

        assertThat(serviceClient.requests).isEmpty()
        assertThat(tasks).hasSize(1)
        tasks.single().run()
        assertThat(serviceClient.requests.single().pageNumber).isEqualTo(1L)
    }

    @ParameterizedTest
    @ValueSource(longs = [2, 3])
    fun `later pages enqueue no warm-up`(pageNumber: Long) {
        warmer().maybePublish(brandToken, pageNumber)

        assertThat(tasks).isEmpty()
    }

    @Test
    fun `read-only requests are suppressed before detaching context`() {
        every { writeMode.isReadOnly() } returns true

        warmer().maybePublish(brandToken, pageNumber = 1)

        assertThat(tasks).isEmpty()
    }

    @Test
    fun `dark-read requests are suppressed before detaching context`() {
        every { requestInformation.getIfInScope() } returns mockk {
            every { isPerfDarkReads } returns true
        }

        warmer().maybePublish(brandToken, pageNumber = 1)

        assertThat(tasks).isEmpty()
    }

    @Test
    fun `Search failure after the caller returns is log-only`() {
        serviceClient.failure = IOException("Search is slow or unavailable")
        warmer().maybePublish(brandToken, pageNumber = 1)

        tasks.single().run()

        assertThat(serviceClient.requests).hasSize(1)
    }

    @Test
    fun `executor rejection is log-only`() {
        warmer(Executor { throw RejectedExecutionException("executor is shutting down") })
            .maybePublish(brandToken, pageNumber = 1)

        assertThat(serviceClient.requests).isEmpty()
    }
}
