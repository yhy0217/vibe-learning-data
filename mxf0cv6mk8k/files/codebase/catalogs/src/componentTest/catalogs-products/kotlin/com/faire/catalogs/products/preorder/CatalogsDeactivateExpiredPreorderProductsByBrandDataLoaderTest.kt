package com.faire.catalogs.products.preorder

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.products.TestImmediatelyConsistentFollowerReadModule
import com.faire.catalogs.products.preorder.service.CatalogsDeactivateExpiredPreorderProductsByBrandDataLoader
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

/**
 * [DeactivateExpiredPreorderProductsByBrandJobHandler.handle] reads [dataLoader]'s results via
 * [Transactor.callFollowerReadOnly], so this test installs
 * [TestImmediatelyConsistentFollowerReadModule] to see products seeded earlier in the same test.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class CatalogsDeactivateExpiredPreorderProductsByBrandDataLoaderTest {
    @MiskTestModule
    private val module = Modules.override(CatalogsBuildersComponentTestModule)
        .with(TestImmediatelyConsistentFollowerReadModule)

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dataLoader: CatalogsDeactivateExpiredPreorderProductsByBrandDataLoader

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        clock.setNow(DateTime(2020, 1, 1, 12, 0, DateTimeZone.UTC))
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `selects every preorderable product once its ship date has passed`() {
        val productTokens: List<Token<PRODUCT>> = List(11) {
            productBuilderProvider.get()
                .makePreorderable(expectedShipDate = clock.currentDateTime().plusDays(5))
                .build(brand)
                .token!!.toToken()
        }

        clock.advance(Duration.ofDays(6))

        assertThat(selectProductTokensToProcess()).containsExactlyInAnyOrderElementsOf(productTokens)
    }

    @Test
    fun `selects mixed-option products based on independent per-option ship date and stopSellingAt thresholds`() {
        val mixedOrderabilityProduct = productBuilderProvider.get()
            .setOrderByDate(clock.currentDateTime().plusDays(5).millis)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
            )
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), IMMEDIATE)
            .build(brand)

        val mixedStopSellingAtProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                stopSellingAt = clock.currentDateTime().plusDays(5),
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                stopSellingAt = clock.currentDateTime().plusDays(10),
            )
            .build(brand)

        val homogeneousProductToUnpublishByShipDate = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                stopSellingAt = clock.currentDateTime().plusDays(10),
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                stopSellingAt = clock.currentDateTime().plusDays(10),
            )
            .build(brand)

        val homogeneousProductToUnpublishByStopSellingAt = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(20),
                stopSellingAt = clock.currentDateTime().plusDays(10),
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(20),
                stopSellingAt = clock.currentDateTime().plusDays(10),
            )
            .build(brand)

        val mixedOrderabilityProductToImmediate = productBuilderProvider.get()
            .setKeepActivePastOrderByDate(true)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(5),
            )
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), IMMEDIATE)
            .build(brand)

        val mixedShipWindowProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(5),
                expectedShipWindowDays = 5,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
            )
            .build(brand)

        val mixedShipWindowProductToKeepPublished = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(5),
                expectedShipWindowDays = 10,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(30),
                expectedShipWindowDays = 30,
            )
            .build(brand)

        // homogeneousProductToUnpublishByShipDate and homogeneousProductToUnpublishByStopSellingAt aren't due yet.
        assertThat(selectProductTokensToProcess()).isEmpty()

        clock.advance(Duration.ofDays(6))

        // Selection is evaluated from the products' as-created state; it does not depend on a prior handler run
        // having mutated anything. The full day-11/day-16 progression once products start getting deactivated or
        // converted is covered by CatalogsExpiredProductPreorderDateJobHandlerTest, which also exercises the
        // handler's processing (not just selection).
        assertThat(selectProductTokensToProcess()).containsExactlyInAnyOrder(
            mixedOrderabilityProduct.token!!.toToken(),
            mixedStopSellingAtProduct.token!!.toToken(),
            mixedOrderabilityProductToImmediate.token!!.toToken(),
            mixedShipWindowProduct.token!!.toToken(),
            mixedShipWindowProductToKeepPublished.token!!.toToken(),
        )
        assertThat(selectProductTokensToProcess()).doesNotContain(
            homogeneousProductToUnpublishByShipDate.token!!.toToken(),
            homogeneousProductToUnpublishByStopSellingAt.token!!.toToken(),
        )
    }

    @Test
    fun `only selects homogeneous-option products once every option has passed its ship window`() {
        val preorderProductToUnpublish = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(5),
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(5),
            )
            .build(brand)

        val preorderProductToATS = productBuilderProvider.get()
            .setKeepActivePastOrderByDate(true)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(5),
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(5),
            )
            .build(brand)

        productBuilderProvider.get()
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "S")), IMMEDIATE)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), IMMEDIATE)
            .build(brand)

        clock.advance(Duration.ofDays(6))

        assertThat(selectProductTokensToProcess()).containsExactlyInAnyOrder(
            preorderProductToUnpublish.token!!.toToken(),
            preorderProductToATS.token!!.toToken(),
        )
    }

    @Test
    fun `selects by Pacific date - ship date at the start of the day and stopSellingAt once the day ends`() {
        clock.setNow(DateTime(2026, 11, 10, 20, 0, DateTimeZone.UTC))
        val products = PacificDayBoundaryProducts.build(productBuilderProvider, brand)
        val productToConvert = products.productToConvert.token!!.toToken<PRODUCT>()
        val productToUnpublish = products.productToUnpublish.token!!.toToken<PRODUCT>()

        clock.setNow(PacificDayBoundaries.NOV_17_11_30_PM_PACIFIC)
        assertThat(selectProductTokensToProcess()).isEmpty()

        clock.setNow(PacificDayBoundaries.NOV_18_12_30_AM_PACIFIC)
        assertThat(selectProductTokensToProcess()).containsExactly(productToConvert)

        clock.setNow(PacificDayBoundaries.NOV_18_11_30_PM_PACIFIC)
        assertThat(selectProductTokensToProcess()).containsExactly(productToConvert)

        clock.setNow(PacificDayBoundaries.NOV_19_12_30_AM_PACIFIC)
        assertThat(selectProductTokensToProcess()).containsExactlyInAnyOrder(productToConvert, productToUnpublish)
    }

    /**
     * Mirrors [DeactivateExpiredPreorderProductsByBrandJobHandler.handle]'s union of the two data
     * loader queries, which together determine every product that needs to be deactivated or
     * converted to immediate orderability.
     */
    private fun selectProductTokensToProcess(): Set<Token<PRODUCT>> {
        return transactor.callFollowerReadOnly { session ->
            val now = clock.currentDateTime()
            dataLoader.productsWithOptionsToDeactivate(session, brand.token, now) +
                dataLoader.productWithOptionsToConvertToImmediate(session, brand.token, now)
        }
    }
}
