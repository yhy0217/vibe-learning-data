package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.products.inventory_signals.service.InventoryInsightsSignalInputChangeHibernateEventListener
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeOptionInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJob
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
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Component test for [InventoryInsightsSignalInputChangeHibernateEventListener].
 *
 * Covers the two behaviors that genuinely require real Hibernate transaction semantics —
 * the in-transaction accumulator + dedup via real `session.getByTokens`, and the
 * post-rollback cleanup of the per-thread accumulator.
 *
 * Sibling event-dispatch and kill-switch behaviors are covered by the unit test in
 * `src/test/`. The integration test in `src/integrationTest/` was deleted in the same PR.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class InventoryInsightsSignalInputChangeHibernateEventListenerComponentTest {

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

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()

        jobPublisher.clearAllJobs()
    }

    @Test
    fun `multiple option updates in same transaction publish one product job per unique product`() {
        val productA = productBuilderProvider.get()
            .addProductOptionVariant("Size", "Small")
            .addProductOptionVariant("Size", "Large")
            .build(brand)
        val productAOptionTokens = productA.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        val productB = productBuilderProvider.get().build(brand)
        val productBOption = productB.options.single().token!!.toToken<PRODUCT_OPTION>()

        require(productAOptionTokens.size >= 2) {
            "Fixture must include at least 2 options on productA for the dedup test"
        }

        val productAToken = productA.token!!.toToken<PRODUCT>()
        val productBToken = productB.token!!.toToken<PRODUCT>()

        jobPublisher.clearAllJobs()

        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionUnitsSold(
                    productOptionToken = productAOptionTokens[0],
                    unitsSold7d = 5L,
                    unitsSold30d = 50L,
                    unitsSold90d = 0L,
                ),
            )
            session.save(
                DbCatalogProductOptionUnitsSold(
                    productOptionToken = productAOptionTokens[1],
                    unitsSold7d = 7L,
                    unitsSold30d = 70L,
                    unitsSold90d = 0L,
                ),
            )
            session.save(
                DbCatalogProductOptionUnitsSold(
                    productOptionToken = productBOption,
                    unitsSold7d = 3L,
                    unitsSold30d = 30L,
                    unitsSold90d = 0L,
                ),
            )
        }

        // Single MaybeRecomputeOptionInventorySignalsJob carrying the full option-token set —
        // the orchestrator collapses all touched options to one Maybe-job per drain. Downstream
        // RecomputeOptionInventorySignalsJob fan-out happens inside the Maybe handler (see
        // MaybeRecomputeOptionInventorySignalsJobHandlerTest).
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .singleElement().extracting { it.productOptionTokens }
            .isEqualTo(setOf(productAOptionTokens[0], productAOptionTokens[1], productBOption))
        // Single MaybeRecomputeProductInventorySignalsJob carrying the deduped product-token set —
        // the orchestrator collapses sibling options to one Maybe-job per drain. Downstream
        // RecomputeProductInventorySignalsJob fan-out happens inside the Maybe handler (see
        // MaybeRecomputeProductInventorySignalsJobHandlerTest).
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .singleElement().extracting { it.productTokens }
            .isEqualTo(setOf(productAToken, productBToken))
    }

    @Test
    fun `rollback clears pending option tokens so the next transaction publishes a clean set`() {
        val product = productBuilderProvider.get().build(brand)
        val productOptionToken: Token<PRODUCT_OPTION> = product.options.single().token!!.toToken()

        jobPublisher.clearAllJobs()

        assertThatThrownBy {
            transactor.callPrimary { session ->
                session.save(
                    DbCatalogProductOptionUnitsSold(
                        productOptionToken = productOptionToken,
                        unitsSold7d = 1L,
                        unitsSold30d = 10L,
                        unitsSold90d = 0L,
                    ),
                )
                throw RuntimeException("force rollback")
            }
        }.hasMessageContaining("force rollback")

        assertThat(jobPublisher.publishedJobs<MaybeRecomputeOptionInventorySignalsJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<MaybeRecomputeProductInventorySignalsJob>()).isEmpty()

        val secondProduct = productBuilderProvider.get().build(brand)
        val secondOptionToken: Token<PRODUCT_OPTION> = secondProduct.options.single().token!!.toToken()

        jobPublisher.clearAllJobs()

        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionUnitsSold(
                    productOptionToken = secondOptionToken,
                    unitsSold7d = 2L,
                    unitsSold30d = 20L,
                    unitsSold90d = 0L,
                ),
            )
        }

        assertThat(jobPublisher.publishedJobs<MaybeRecomputeOptionInventorySignalsJob>())
            .singleElement().extracting { it.productOptionTokens }
            .isEqualTo(setOf(secondOptionToken))
        assertThat(jobPublisher.publishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .singleElement().extracting { it.productTokens }
            .isEqualTo(setOf<Token<PRODUCT>>(secondProduct.token!!.toToken()))
    }
}
