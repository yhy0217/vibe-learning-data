package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.inventory_signals.service.BrandLowStockLeadTimeChangeListener
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.NoopJobPublisher
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.event.spi.PostUpdateEvent
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class BrandLowStockLeadTimeChangeListenerTest {

    private val jobPublisher = NoopJobPublisher()

    private lateinit var listener: BrandLowStockLeadTimeChangeListener

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        listener = BrandLowStockLeadTimeChangeListener(
            jobPublisherProvider = Provider { jobPublisher },
        )
    }

    @Test
    fun `publishes RecomputeBrandInventorySignalsJob when lowStockLeadTimeDays changes`() {
        listener.onPostUpdate(brandUpdateEvent(oldLeadTime = null, newLeadTime = 30))

        assertSingleFanOutJobPublished()
    }

    @Test
    fun `publishes RecomputeBrandInventorySignalsJob when lowStockLeadTimeDays is first set to a value matching the global default`() {
        listener.onPostUpdate(brandUpdateEvent(oldLeadTime = null, newLeadTime = 14))

        assertSingleFanOutJobPublished()
    }

    @Test
    fun `does not publish when lowStockLeadTimeDays is unchanged`() {
        listener.onPostUpdate(brandUpdateEvent(oldLeadTime = 14, newLeadTime = 14))

        assertThat(jobPublisher.takePublishedJobs<RecomputeBrandInventorySignalsJob>()).isEmpty()
    }

    private fun assertSingleFanOutJobPublished() {
        assertThat(jobPublisher.takePublishedJobs<RecomputeBrandInventorySignalsJob>())
            .singleElement()
            .extracting { it.brandToken }
            .isEqualTo(brandToken)
    }

    private fun brandUpdateEvent(oldLeadTime: Int?, newLeadTime: Int?): PostUpdateEvent {
        val entity = mockk<DbCatalogBrand> { every { token } returns brandToken }
        return mockk {
            every { this@mockk.entity } returns entity
            every { persister.propertyNames } returns arrayOf("lowStockLeadTimeDays")
            every { oldState } returns arrayOf<Any?>(oldLeadTime)
            every { state } returns arrayOf<Any?>(newLeadTime)
        }
    }
}
