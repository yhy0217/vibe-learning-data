package com.faire.product_purchasability

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.NoopJobPublisher
import com.faire.product.DbBackendProductOption
import com.faire.product.DbBackendProductOptionStatesData
import com.faire.proto.data.Product.State
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.event.spi.PostUpdateEvent
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RecentlyOosOptionsBannerResetListenerUnitTest {
    private lateinit var jobPublisher: NoopJobPublisher
    private lateinit var listener: RecentlyOosOptionsBannerResetListener

    @BeforeEach
    fun setUp() {
        jobPublisher = NoopJobPublisher()
        listener = RecentlyOosOptionsBannerResetListener(Provider<JobPublisher> { jobPublisher })
    }

    @Test
    fun `publishes a reset job for the option's brand when state goes FOR_SALE to SALES_PAUSED`() {
        val brandToken = Token.generate<BRAND>()

        listener.onPostUpdate(
            updateEvent(brandToken = brandToken, oldState = FOR_SALE, newState = SALES_PAUSED),
        )

        val job = jobPublisher.lastPublishedJob<RecentlyOosOptionsBannerResetJob>()
        assertThat(job).isNotNull()
        assertThat(job!!.brandToken).isEqualTo(brandToken)
    }

    @Test
    fun `does not publish a job when the state does not change`() {
        listener.onPostUpdate(
            updateEvent(oldState = FOR_SALE, newState = FOR_SALE),
        )

        assertThat(jobPublisher.lastPublishedJob<RecentlyOosOptionsBannerResetJob>()).isNull()
    }

    @Test
    fun `does not publish a job when transitioning to NOT_FOR_SALE`() {
        listener.onPostUpdate(
            updateEvent(oldState = FOR_SALE, newState = NOT_FOR_SALE),
        )

        assertThat(jobPublisher.lastPublishedJob<RecentlyOosOptionsBannerResetJob>()).isNull()
    }

    @Test
    fun `does not publish a job for an unrelated entity`() {
        val event = mockk<PostUpdateEvent> { every { this@mockk.entity } returns mockk() }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.lastPublishedJob<RecentlyOosOptionsBannerResetJob>()).isNull()
    }

    private fun updateEvent(
        brandToken: Token<BRAND> = Token.generate(),
        oldState: State?,
        newState: State?,
    ): PostUpdateEvent {
        val entityMock = mockk<DbBackendProductOption> {
            every { this@mockk.brandToken } returns brandToken
        }
        val oldStatesData = oldState?.let { mockk<DbBackendProductOptionStatesData> { every { state } returns it } }
        val newStatesData = newState?.let { mockk<DbBackendProductOptionStatesData> { every { state } returns it } }
        return mockk {
            every { entity } returns entityMock
            every { persister.propertyNames } returns arrayOf(DbBackendProductOption::states.name)
            every { this@mockk.oldState } returns arrayOf<Any?>(oldStatesData)
            every { this@mockk.state } returns arrayOf<Any?>(newStatesData)
        }
    }
}
