package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionStatesData
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric.Source
import com.faire.catalogs.products.inventory_signals.service.InventorySignalUpdateListener
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeOptionInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.jobqueue.NoopJobPublisher
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.event.spi.PostUpdateEvent
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.INVENTORY)
internal class InventorySignalUpdateListenerTest {

    private val jobPublisher = NoopJobPublisher()

    private lateinit var listener: InventorySignalUpdateListener

    private val testOptionToken = Token.generate<PRODUCT_OPTION>()
    private val testProductToken = Token.generate<PRODUCT>()

    @BeforeEach
    fun setUp() {
        listener = InventorySignalUpdateListener(
            jobPublisherProvider = Provider { jobPublisher },
        )
    }

    @Test
    fun `onPostUpdate for available inventory unit enqueues both jobs when on-hand units change`() {
        val entity = mockk<DbCatalogsProductOptionAvailableInventoryUnit> {
            every { productOptionToken } returns testOptionToken
            every { productToken } returns testProductToken
        }
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns entity
            every { persister.propertyNames } returns
                arrayOf("version", "updatedAt", "_replicatedOnHandUnits", "_replicatedCommittedUnits")
            every { oldState } returns arrayOf<Any?>(1L, 1L.toDateTime(), 0L, 0L)
            every { state } returns arrayOf<Any?>(2L, 2L.toDateTime(), 5L, 0L)
        }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(testOptionToken)))
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(testProductToken)))
        assertInventoryUpdateRequestCount(1)
    }

    @Test
    fun `onPostUpdate for available inventory unit enqueues both jobs when committed units change`() {
        val entity = mockk<DbCatalogsProductOptionAvailableInventoryUnit> {
            every { productOptionToken } returns testOptionToken
            every { productToken } returns testProductToken
        }
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns entity
            every { persister.propertyNames } returns
                arrayOf("version", "updatedAt", "_replicatedOnHandUnits", "_replicatedCommittedUnits")
            every { oldState } returns arrayOf<Any?>(1L, 1L.toDateTime(), 10L, 3L)
            every { state } returns arrayOf<Any?>(2L, 2L.toDateTime(), 10L, 5L)
        }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(testOptionToken)))
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(testProductToken)))
    }

    @Test
    fun `onPostUpdate for available inventory unit does not enqueue when only updatedAt and version change`() {
        val entity = mockk<DbCatalogsProductOptionAvailableInventoryUnit> {
            every { productOptionToken } returns testOptionToken
            every { productToken } returns testProductToken
        }
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns entity
            // `UpdateTimestampListener` rewrites `updatedAt` on every non-backfill update before PostUpdate fires,
            // so a real production "version-only" event always carries an updatedAt diff too. The whitelist must
            // ignore both and still suppress when no inventory column changed.
            every { persister.propertyNames } returns
                arrayOf("version", "updatedAt", "_replicatedOnHandUnits", "_replicatedCommittedUnits")
            every { oldState } returns arrayOf<Any?>(1L, 1L.toDateTime(), 5L, 3L)
            every { state } returns arrayOf<Any?>(2L, 2L.toDateTime(), 5L, 3L)
        }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>()).isEmpty()
    }

    @Test
    fun `onPostUpdate for product option enqueues both jobs when backorderedUntilDate changes`() {
        val oldStates = mockk<DbCatalogProductOptionStatesData> {
            every { backorderedUntilDate } returns 1L.toDateTime()
            every { isDeleted } returns false
        }
        val newStates = mockk<DbCatalogProductOptionStatesData> {
            every { backorderedUntilDate } returns 2L.toDateTime()
            every { isDeleted } returns false
        }
        val entity = mockk<DbCatalogProductOption> {
            every { token } returns testOptionToken
            every { productToken } returns testProductToken
            every { states } returns newStates
        }
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns entity
            every { persister.propertyNames } returns arrayOf("states", "brandAvailability")
            every { oldState } returns arrayOf<Any?>(oldStates, IN_STOCK)
            every { state } returns arrayOf<Any?>(newStates, IN_STOCK)
        }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(testOptionToken)))
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(testProductToken)))
    }

    @Test
    fun `onPostUpdate for product option enqueues both jobs when brandAvailability changes`() {
        val sharedDate = 1L.toDateTime()
        val oldStates = mockk<DbCatalogProductOptionStatesData> {
            every { backorderedUntilDate } returns sharedDate
            every { isDeleted } returns false
        }
        val newStates = mockk<DbCatalogProductOptionStatesData> {
            every { backorderedUntilDate } returns sharedDate
            every { isDeleted } returns false
        }
        val entity = mockk<DbCatalogProductOption> {
            every { token } returns testOptionToken
            every { productToken } returns testProductToken
            every { states } returns newStates
        }
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns entity
            every { persister.propertyNames } returns arrayOf("states", "brandAvailability")
            every { oldState } returns arrayOf<Any?>(oldStates, OUT_OF_STOCK)
            every { state } returns arrayOf<Any?>(newStates, IN_STOCK)
        }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(testOptionToken)))
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(testProductToken)))
    }

    @Test
    fun `onPostUpdate for option non-deleted to deleted transition publishes product job only`() {
        val oldStates = mockk<DbCatalogProductOptionStatesData> {
            every { isDeleted } returns false
        }
        val newStates = mockk<DbCatalogProductOptionStatesData> {
            every { isDeleted } returns true
        }
        val entity = mockk<DbCatalogProductOption> {
            every { token } returns testOptionToken
            every { productToken } returns testProductToken
            every { states } returns newStates
        }
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns entity
            every { persister.propertyNames } returns arrayOf("states")
            every { oldState } returns arrayOf<Any?>(oldStates)
            every { state } returns arrayOf<Any?>(newStates)
        }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(testProductToken)))
    }

    @Test
    fun `onPostUpdate for option deleted to non-deleted transition publishes both jobs`() {
        val oldStates = mockk<DbCatalogProductOptionStatesData> {
            every { isDeleted } returns true
        }
        val newStates = mockk<DbCatalogProductOptionStatesData> {
            every { isDeleted } returns false
        }
        val entity = mockk<DbCatalogProductOption> {
            every { token } returns testOptionToken
            every { productToken } returns testProductToken
            every { states } returns newStates
        }
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns entity
            every { persister.propertyNames } returns arrayOf("states")
            every { oldState } returns arrayOf<Any?>(oldStates)
            every { state } returns arrayOf<Any?>(newStates)
        }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(testOptionToken)))
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(testProductToken)))
    }

    @Test
    fun `onPostUpdate for still-deleted option publishes nothing`() {
        val oldStates = mockk<DbCatalogProductOptionStatesData> {
            every { isDeleted } returns true
        }
        val newStates = mockk<DbCatalogProductOptionStatesData> {
            every { isDeleted } returns true
        }
        val entity = mockk<DbCatalogProductOption> {
            every { token } returns testOptionToken
            every { productToken } returns testProductToken
            every { states } returns newStates
        }
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns entity
            every { persister.propertyNames } returns arrayOf("states")
            every { oldState } returns arrayOf<Any?>(oldStates)
            every { state } returns arrayOf<Any?>(newStates)
        }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>()).isEmpty()
    }

    @Test
    fun `onPostUpdate for product option does not enqueue when only unrelated fields change`() {
        val sharedDate = 1L.toDateTime()
        val oldStates = mockk<DbCatalogProductOptionStatesData> {
            every { backorderedUntilDate } returns sharedDate
            every { isDeleted } returns false
        }
        val newStates = mockk<DbCatalogProductOptionStatesData> {
            every { backorderedUntilDate } returns sharedDate
            every { isDeleted } returns false
        }
        val entity = mockk<DbCatalogProductOption> {
            every { token } returns testOptionToken
            every { productToken } returns testProductToken
            every { states } returns newStates
        }
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns entity
            every { persister.propertyNames } returns arrayOf("states", "brandAvailability", "name")
            every { oldState } returns arrayOf<Any?>(oldStates, IN_STOCK, "oldName")
            every { state } returns arrayOf<Any?>(newStates, IN_STOCK, "newName")
        }

        listener.onPostUpdate(event)

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>()).isEmpty()
    }

    private fun assertInventoryUpdateRequestCount(optionCount: Int) {
        assertThatMetric(OptionInventorySignalRecomputeRequestMetric)
            .withLabels(OptionInventorySignalRecomputeRequestMetric.Labels.SOURCE withValue Source.INVENTORY_UPDATE)
            .hasCountOf(optionCount)
            .recordedNoOtherMetrics()
    }
}
