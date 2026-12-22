package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
import com.faire.catalogs.products.sync.jobs.RecomputeOptionInventorySignalsJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Integration tests for [RecomputeOptionInventorySignalsJobHandler] covering only the flows that **earn** the
 * integration layer — non-coverable wiring between the option handler and the SQS module binding. The basic
 * option-level upsert and idempotency paths are covered by the unit tests at
 * [RecomputeOptionInventorySignalsJobHandlerTest]; the product-handler wiring (annotation-driven reindex,
 * product queue dispatch) lives in the sibling
 * [RecomputeProductInventorySignalsJobHandlerIntegrationTest].
 *
 * Each surviving test below names the wiring it protects.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class RecomputeOptionInventorySignalsJobHandlerIntegrationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get()
            .setAvailableUnits(50L)
            .build(brand)
        productOptionToken = product.options.single().token!!.toToken()

        jobPublisher.clearAllJobs()
    }

    /**
     * Flow protected: published `RecomputeOptionInventorySignalsJob` → SQS queue (configured by
     * `RecomputeInventorySignalsJobModule`) → handler invocation → DB writes. Criterion: **non-coverable
     * wiring** — the SQS `bindJobHandler` registration only resolves at runtime startup, so a unit/component
     * test invoking the handler directly cannot detect a missing or misconfigured binding.
     */
    @Test
    @RunJobs
    fun `published RecomputeOptionInventorySignalsJob is dispatched to the handler and writes signal rows`() {
        seedUnitsSold(unitsSold7d = 5L, unitsSold30d = 10L)
        jobPublisher.clearAllJobs()

        jobPublisher.publish(RecomputeOptionInventorySignalsJob(productOptionToken = productOptionToken))

        assertThat(loadOptionSignal()).isNotNull()
    }

    private fun seedUnitsSold(unitsSold7d: Long, unitsSold30d: Long) {
        transactor.callPrimary { session ->
            val existing = ProductOptionUnitsSoldQueries.findByTokenOrNull(session, productOptionToken)
            if (existing != null) {
                existing.unitsSold7d = unitsSold7d
                existing.unitsSold30d = unitsSold30d
                session.update(existing)
            } else {
                session.save(
                    DbCatalogProductOptionUnitsSold(
                        productOptionToken = productOptionToken,
                        unitsSold7d = unitsSold7d,
                        unitsSold30d = unitsSold30d,
                        unitsSold90d = 0L,
                    ),
                )
            }
        }
    }

    private fun loadOptionSignal() = transactor.callPrimaryReadOnly { session ->
        ProductOptionInventorySignalsQueries.findByTokenOrNull(session, productOptionToken)
    }
}
