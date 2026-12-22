package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.service.ProductOptionInventorySignalsWriter
import com.faire.catalogs.products.sync.jobs.RecomputeProductInventorySignalsJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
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
 * Integration tests for [RecomputeProductInventorySignalsJobHandler] covering only the flows that **earn** the
 * integration layer — non-coverable wiring between the product handler and the SQS module binding. The product-level
 * rollup logic, skip-if-unchanged, and soft-deleted-option exclusion are covered by the unit tests at
 * [RecomputeProductInventorySignalsJobHandlerTest]; the option-handler wiring lives in the sibling
 * [RecomputeOptionInventorySignalsJobHandlerIntegrationTest].
 *
 * Each surviving test below names the wiring it protects.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class RecomputeProductInventorySignalsJobHandlerIntegrationTest {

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
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get()
            .setAvailableUnits(50L)
            .build(brand)
        productToken = product.token!!.toToken()
        productOptionToken = product.options.single().token!!.toToken()

        jobPublisher.clearAllJobs()
    }

    /**
     * Flow protected: published `RecomputeProductInventorySignalsJob` → SQS queue (configured by
     * `RecomputeInventorySignalsJobModule`) → handler invocation → DB writes. Criterion: **non-coverable
     * wiring** — the SQS `bindJobHandler` registration only resolves at runtime startup, so a unit/component
     * test invoking the handler directly cannot detect a missing or misconfigured binding.
     */
    @Test
    @RunJobs
    fun `published RecomputeProductInventorySignalsJob is dispatched to the handler and writes the product signal row`() {
        seedOptionSignal(inventoryStatus = ProductOptionInventoryStatus.IN_STOCK, isSellingFast = false)
        jobPublisher.clearAllJobs()

        jobPublisher.publish(RecomputeProductInventorySignalsJob(productToken = productToken))

        assertThat(loadProductSignal()).isNotNull()
    }

    /**
     * Flow protected: `DeduperJobPreprocessor` on the recompute-product-inventory-signals queue. N publishes
     * of the same `RecomputeProductInventorySignalsJob` within a single publisher transaction collapse to
     * one SQS message. Criterion: **non-coverable wiring** — the dedup preprocessor is installed in
     * `RecomputeInventorySignalsJobModule.install` and is only exercised end-to-end with the real publisher.
     */
    @Test
    fun `DeduperJobPreprocessor collapses sibling RecomputeProductInventorySignalsJob publishes within one transaction`() {
        jobPublisher.clearAllJobs()

        transactor.callPrimary {
            repeat(3) {
                jobPublisher.publish(RecomputeProductInventorySignalsJob(productToken = productToken))
            }
        }

        val productJobs = jobPublisher.publishedJobs<RecomputeProductInventorySignalsJob>()
            .filter { it.productToken == productToken }
        assertThat(productJobs).hasSize(1)
    }

    private fun seedOptionSignal(inventoryStatus: ProductOptionInventoryStatus, isSellingFast: Boolean) {
        transactor.callPrimary { session ->
            ProductOptionInventorySignalsWriter.upsert(
                session = session,
                productOptionToken = productOptionToken,
                inventoryStatus = inventoryStatus,
                isSellingFast = isSellingFast,
            )
        }
    }

    private fun loadProductSignal() = transactor.callPrimaryReadOnly { session ->
        ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)
    }
}
