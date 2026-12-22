package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric.Source
import com.faire.catalogs.products.inventory_signals.service.InventoryInsightsSignalInputChangeHibernateEventListener
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeOptionInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.jobqueue.NoopJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostUpdateEvent
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.INVENTORY)
internal class InventoryInsightsSignalInputChangeHibernateEventListenerTest {

    private val session = TaskCapturingWriteSession()
    private val transactor: Transactor = mockk {
        every { joinReadWrite() } returns session
    }

    private val testOptionToken = Token.generate<PRODUCT_OPTION>()
    private val testProductToken = Token.generate<PRODUCT>()

    private lateinit var jobPublisher: NoopJobPublisher
    private lateinit var listener: InventoryInsightsSignalInputChangeHibernateEventListener

    @BeforeEach
    fun setUp() {
        clearPendingOptionTokensThreadLocal()
        jobPublisher = NoopJobPublisher()
        listener = InventoryInsightsSignalInputChangeHibernateEventListener(
            jobPublisherProvider = Provider { jobPublisher },
            transactorProvider = Provider { transactor },
        )
        session.clearTasks()
    }

    @Test
    fun `onPostInsert registers a pre-commit task that publishes option and Maybe jobs via the orchestrator`() {
        val dbUnitsSold = mockk<DbCatalogProductOptionUnitsSold> {
            every { productOptionToken } returns testOptionToken
        }
        val event = mockk<PostInsertEvent> {
            every { this@mockk.entity } returns dbUnitsSold
        }
        // Resolve the option -> product lookup so the orchestrator emits a MaybeRecomputeProductInventorySignalsJob.
        val dbOption = mockk<DbCatalogProductOption> {
            every { productToken } returns testProductToken
        }
        every {
            session.delegate.getByTokens(DbCatalogProductOption::class.java, any<Collection<Token<PRODUCT_OPTION>>>())
        } returns listOf(dbOption)

        listener.onPostInsert(event)

        with(session) {
            assertThat(postRollbackTasks).hasSize(1)
            assertThat(preCommitTasks).hasSize(1)
        }
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>()).isEmpty()

        session.preCommitTasks.single().run()

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(testOptionToken)))
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(testProductToken)))
        assertUnitsSoldSyncRequestCount(1)
    }

    @Test
    fun `pre-commit drain records the full touched-set size on UNITS_SOLD_SYNC`() {
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()
        val firstUnitsSold = mockk<DbCatalogProductOptionUnitsSold> {
            every { productOptionToken } returns testOptionToken
        }
        val secondUnitsSold = mockk<DbCatalogProductOptionUnitsSold> {
            every { productOptionToken } returns secondOptionToken
        }
        val dbOption = mockk<DbCatalogProductOption> {
            every { productToken } returns testProductToken
        }
        every {
            session.delegate.getByTokens(DbCatalogProductOption::class.java, any<Collection<Token<PRODUCT_OPTION>>>())
        } returns listOf(dbOption)

        listener.onPostInsert(
            mockk<PostInsertEvent> {
                every { entity } returns firstUnitsSold
            },
        )
        listener.onPostInsert(
            mockk<PostInsertEvent> {
                every { entity } returns secondUnitsSold
            },
        )

        session.preCommitTasks.single().run()

        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .containsExactly(
                MaybeRecomputeOptionInventorySignalsJob(
                    productOptionTokens = setOf(testOptionToken, secondOptionToken),
                ),
            )
        assertUnitsSoldSyncRequestCount(2)
    }

    @Test
    fun `onPostUpdate does not register when no tracked property changed`() {
        val dbUnitsSold = DbCatalogProductOptionUnitsSold(
            productOptionToken = testOptionToken,
            unitsSold7d = 5L,
            unitsSold30d = 42L,
            unitsSold90d = 0L,
        )
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns dbUnitsSold
            every { persister.propertyNames } returns
                arrayOf("version", "updatedAt", "unitsSold7d", "unitsSold30d")
            every { oldState } returns arrayOf<Any?>(1L, 0L, 5L, 42L)
            every { state } returns arrayOf<Any?>(2L, 1L, 5L, 42L)
        }

        listener.onPostUpdate(event)

        with(session) {
            assertThat(preCommitTasks).isEmpty()
            assertThat(postRollbackTasks).isEmpty()
        }
    }

    @Test
    fun `onPostUpdate registers when a tracked unitsSold property changed`() {
        val dbUnitsSold = DbCatalogProductOptionUnitsSold(
            productOptionToken = testOptionToken,
            unitsSold7d = 5L,
            unitsSold30d = 42L,
            unitsSold90d = 0L,
        )
        val event = mockk<PostUpdateEvent> {
            every { this@mockk.entity } returns dbUnitsSold
            every { persister.propertyNames } returns
                arrayOf("version", "updatedAt", "unitsSold7d", "unitsSold30d")
            every { oldState } returns arrayOf<Any?>(1L, 0L, 5L, 42L)
            every { state } returns arrayOf<Any?>(2L, 1L, 10L, 42L)
        }

        listener.onPostUpdate(event)

        with(session) {
            assertThat(preCommitTasks).hasSize(1)
            assertThat(postRollbackTasks).hasSize(1)
        }
    }

    @Test
    fun `onPostDelete registers a pre-commit task that publishes the option token`() {
        val dbUnitsSold = mockk<DbCatalogProductOptionUnitsSold> {
            every { productOptionToken } returns testOptionToken
        }
        val event = mockk<PostDeleteEvent> {
            every { this@mockk.entity } returns dbUnitsSold
        }

        listener.onPostDelete(event)

        with(session) {
            assertThat(preCommitTasks).hasSize(1)
            assertThat(postRollbackTasks).hasSize(1)
        }
    }

    private fun clearPendingOptionTokensThreadLocal() {
        val holderClass = Class.forName(
            "com.faire.catalogs.products.inventory_signals.service.InventoryInsightsSignalInputChangeHibernateEventListenerKt",
        )
        val field = holderClass.getDeclaredField("pendingOptionTokens")
        field.isAccessible = true
        (field.get(null) as ThreadLocal<*>).remove()
    }

    private class TaskCapturingWriteSession(
        val delegate: WriteSession = mockk(relaxed = true),
    ) : WriteSession by delegate {
        val preCommitTasks = mutableListOf<Runnable>()
        val postRollbackTasks = mutableListOf<Runnable>()

        override fun addPreCommitTask(runnable: Runnable) {
            preCommitTasks.add(runnable)
        }

        override fun addPostRollbackTask(runnable: Runnable) {
            postRollbackTasks.add(runnable)
        }

        fun clearTasks() {
            preCommitTasks.clear()
            postRollbackTasks.clear()
        }
    }

    private fun assertUnitsSoldSyncRequestCount(optionCount: Int) {
        assertThatMetric(OptionInventorySignalRecomputeRequestMetric)
            .withLabels(OptionInventorySignalRecomputeRequestMetric.Labels.SOURCE withValue Source.UNITS_SOLD_SYNC)
            .hasCountOf(optionCount)
            .recordedNoOtherMetrics()
    }
}
