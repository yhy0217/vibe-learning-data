package com.faire.catalogs.products.preorder

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.preorder.jobs.ExpiredProductPreorderDateJob
import com.faire.catalogs.products.service.ProductManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.assertLifecycleState
import com.faire.product.getOption
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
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

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class ExpiredProductPreorderDateJobHandlerTest {
    @MiskTestModule
    private val module = Modules.override(CatalogsBuildersComponentTestModule)
        .with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var handler: ExpiredProductPreorderDateJobHandler

    @Inject
    private lateinit var productManager: ProductManager

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        clock.setNow(DateTime(2020, 1, 1, 12, 0, DateTimeZone.UTC))
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `skips stale follower candidate when stopSellingAt moved to future on primary`() {
        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(20),
                stopSellingAt = clock.currentDateTime().plusDays(5),
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(20),
                stopSellingAt = clock.currentDateTime().plusDays(5),
            )
            .build(brand)
        product.assertLifecycleState(PUBLISHED)

        clock.advance(Duration.ofDays(6))

        val futureStopSellingAt = clock.currentDateTime().plusDays(30)
        val futureExpectedShipDate = clock.currentDateTime().plusDays(40)
        val currentProduct = loadProduct(product.token!!)
        productManager.updateProduct(
            currentProduct.copy(
                expectedShipDate = futureExpectedShipDate.millis,
                options = currentProduct.options.map { option ->
                    option.copy(
                        orderabilityType = PREORDER,
                        stopSellingAt = futureStopSellingAt.millis,
                        expectedShipDate = futureExpectedShipDate.millis,
                    )
                },
            ).toBrandProductUpdate(),
        )

        assertHandlerDoesNotMutate(loadProduct(product.token!!))
    }

    @Test
    fun `skips stale follower candidate when expectedShipDate moved to future on primary`() {
        val product = productBuilderProvider.get()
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
        product.assertLifecycleState(PUBLISHED)

        clock.advance(Duration.ofDays(6))

        val futureExpectedShipDate = clock.currentDateTime().plusDays(30)
        val currentProduct = loadProduct(product.token!!)
        productManager.updateProduct(
            currentProduct.copy(
                keepActivePastOrderByDate = true,
                expectedShipDate = futureExpectedShipDate.millis,
                options = currentProduct.options.map { option ->
                    option.copy(
                        orderabilityType = PREORDER,
                        expectedShipDate = futureExpectedShipDate.millis,
                    )
                },
            ).toBrandProductUpdate(),
        )

        assertHandlerDoesNotMutate(loadProduct(product.token!!))
    }

    @Test
    fun `deactivate preorderable products after ship date or stopSellingAt - mixed option orderability`() {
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

        val createdProducts = listOf(
            mixedOrderabilityProduct,
            mixedStopSellingAtProduct,
            homogeneousProductToUnpublishByShipDate,
            homogeneousProductToUnpublishByStopSellingAt,
            mixedOrderabilityProductToImmediate,
            mixedShipWindowProduct,
            mixedShipWindowProductToKeepPublished,
        )
        val productTokens: List<Token<PRODUCT>> = createdProducts.map { it.token!!.toToken() }

        runJob(productTokens)
        for (createdProduct in createdProducts) { loadProduct(createdProduct.token!!).assertLifecycleState(PUBLISHED) }

        clock.advance(Duration.ofDays(6))
        runJob(productTokens)

        with(loadProduct(mixedOrderabilityProduct.token!!)) {
            assertThat(preorderable).isFalse()
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(0)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(1)
            getOption("S").assertLifecycleState(UNPUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        with(loadProduct(mixedStopSellingAtProduct.token!!)) {
            assertThat(preorderable).isTrue()
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(1)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(UNPUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        with(loadProduct(homogeneousProductToUnpublishByShipDate.token!!)) {
            assertThat(preorderable).isTrue()
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(2L)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(PUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        with(loadProduct(homogeneousProductToUnpublishByStopSellingAt.token!!)) {
            assertThat(preorderable).isTrue()
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(2L)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(PUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        with(loadProduct(mixedOrderabilityProductToImmediate.token!!)) {
            assertThat(preorderable).isFalse()
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(0)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(2)
            getOption("S").assertLifecycleState(PUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        with(loadProduct(mixedShipWindowProduct.token!!)) {
            assertThat(preorderable).isTrue()
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(1)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(UNPUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        val mixedShipWindowProductToKeepPublishedAfter6Days = loadProduct(mixedShipWindowProductToKeepPublished.token!!)
        with(mixedShipWindowProductToKeepPublishedAfter6Days) {
            assertThat(preorderable).isTrue()
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(1)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(UNPUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        clock.advance(Duration.ofDays(5))
        runJob(productTokens)

        with(loadProduct(mixedOrderabilityProduct.token!!)) {
            assertThat(preorderable).isFalse()
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(0)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(1)
            getOption("S").assertLifecycleState(UNPUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        with(loadProduct(mixedStopSellingAtProduct.token!!)) {
            // Both options are still PUBLISHED because the product had both preorder options that would be
            // UNPUBLISHED at the same time. This resulted in the product being UNPUBLISHED instead
            assertThat(preorderable).isTrue()
            assertThat(lifecycleState).isEqualTo(UNPUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(1)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(UNPUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        with(loadProduct(homogeneousProductToUnpublishByShipDate.token!!)) {
            // Both options are still PUBLISHED because the product had both preorder options that would be
            // UNPUBLISHED at the same time. This resulted in the product being UNPUBLISHED instead
            assertThat(preorderable).isTrue()
            assertThat(lifecycleState).isEqualTo(UNPUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(2L)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(PUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        with(loadProduct(homogeneousProductToUnpublishByStopSellingAt.token!!)) {
            // Both options are still PUBLISHED because the product had both preorder options that would be
            // UNPUBLISHED at the same time. This resulted in the product being UNPUBLISHED instead
            assertThat(preorderable).isTrue()
            assertThat(lifecycleState).isEqualTo(UNPUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(2L)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(PUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        with(loadProduct(mixedShipWindowProduct.token!!)) {
            // Option M is still PUBLISHED because it was the only option that was PUBLISHED at the time the whole
            // product would be UNPUBLISHED
            assertThat(preorderable).isTrue()
            assertThat(lifecycleState).isEqualTo(UNPUBLISHED)
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(1)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(UNPUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        val mixedShipWindowProductToKeepPublishedAfter11Days = loadProduct(mixedShipWindowProductToKeepPublished.token!!)
        assertThat(mixedShipWindowProductToKeepPublishedAfter6Days).isEqualTo(mixedShipWindowProductToKeepPublishedAfter11Days)

        clock.advance(Duration.ofDays(5))
        runJob(productTokens)

        val mixedShipWindowProductToKeepPublishedAfter16Days = loadProduct(mixedShipWindowProductToKeepPublished.token!!)
        assertThat(mixedShipWindowProductToKeepPublishedAfter11Days).isEqualTo(mixedShipWindowProductToKeepPublishedAfter16Days)
    }

    @Test
    fun `only deactivate preorderable products on the end of ship window - homogenous option orderability`() {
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
        preorderProductToUnpublish.assertLifecycleState(PUBLISHED)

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
        preorderProductToATS.assertLifecycleState(PUBLISHED)

        clock.advance(Duration.ofDays(6))
        runJob(listOf(preorderProductToUnpublish, preorderProductToATS).map { it.token!!.toToken() })

        with(loadProduct(preorderProductToUnpublish.token!!)) {
            assertLifecycleState(UNPUBLISHED)
            assertThat(preorderable).isTrue()
        }
        with(loadProduct(preorderProductToATS.token!!)) {
            assertLifecycleState(PUBLISHED)
            assertThat(preorderable).isFalse()
        }
    }

    @Test
    fun `converts to ATS when the ship date starts in Pacific and unpublishes once the stopSellingAt day ends`() {
        clock.setNow(DateTime(2026, 11, 10, 20, 0, DateTimeZone.UTC))
        val products = PacificDayBoundaryProducts.build(productBuilderProvider, brand)
        val convertToken = products.productToConvert.token!!
        val unpublishToken = products.productToUnpublish.token!!

        clock.setNow(PacificDayBoundaries.NOV_17_11_30_PM_PACIFIC)
        assertHandlerDoesNotMutate(loadProduct(convertToken))
        assertHandlerDoesNotMutate(loadProduct(unpublishToken))

        clock.setNow(PacificDayBoundaries.NOV_18_12_30_AM_PACIFIC)
        val productToUnpublishBeforeStopSellingAtEnds = loadProduct(unpublishToken)
        runJob(listOf(convertToken.toToken(), unpublishToken.toToken()))

        with(loadProduct(convertToken)) {
            assertLifecycleState(PUBLISHED)
            assertThat(preorderable).isFalse()
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(0)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(2)
        }
        assertThat(loadProduct(unpublishToken)).isEqualTo(productToUnpublishBeforeStopSellingAtEnds)

        clock.setNow(PacificDayBoundaries.NOV_18_11_30_PM_PACIFIC)
        assertHandlerDoesNotMutate(loadProduct(unpublishToken))

        clock.setNow(PacificDayBoundaries.NOV_19_12_30_AM_PACIFIC)
        runJob(listOf(unpublishToken.toToken()))

        with(loadProduct(unpublishToken)) {
            assertLifecycleState(UNPUBLISHED)
            assertThat(preorderable).isTrue()
        }
    }

    @Test
    fun `keep task running after throw product collection exception`() {
        val product = productBuilderProvider.get()
            .makePreorderable(expectedShipDate = clock.currentDateTime().plusDays(5))
            .build(brand)

        serviceEventFixture.createProductBasedCollection(
            brandToken = brand.token,
            products = listOf(product.token!!.toToken()),
        )

        clock.advance(Duration.ofDays(6))
        runJob(listOf(product.token!!.toToken()))

        loadProduct(product.token!!).assertLifecycleState(PUBLISHED)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `skip product with keepActivePastOrderByDate when ship window end is still in future`() {
        val productWithFutureShipWindowEnd = productBuilderProvider.get()
            .setKeepActivePastOrderByDate(true)
            .setOrderByDate(clock.currentDateTime().plusDays(5).millis)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                expectedShipWindowDays = 60, // Window ends at day 70
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                expectedShipWindowDays = 60,
            )
            .build(brand)
        productWithFutureShipWindowEnd.assertLifecycleState(PUBLISHED)

        // Advance clock so expectedShipDate start is in the past (day 15)
        // but window end is still in the future (day 70)
        clock.advance(Duration.ofDays(15))
        runJob(listOf(productWithFutureShipWindowEnd.token!!.toToken()))

        // Assert that the skip log was published
        assertThat(TestInfoAppender.removeLastMessageContaining("Skipping product with future ship window end"))
            .isNotNull()

        with(loadProduct(productWithFutureShipWindowEnd.token!!)) {
            // Product should remain unchanged
            assertLifecycleState(PUBLISHED)
            assertThat(preorderable).isTrue()
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(2)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(0)
            getOption("S").assertLifecycleState(PUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }

        // Now advance past the ship window end (day 71)
        clock.advance(Duration.ofDays(56))
        runJob(listOf(productWithFutureShipWindowEnd.token!!.toToken()))

        with(loadProduct(productWithFutureShipWindowEnd.token!!)) {
            // Now the product should be converted to IMMEDIATE orderability
            assertLifecycleState(PUBLISHED)
            assertThat(preorderable).isFalse()
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(0)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(2)
            getOption("S").assertLifecycleState(PUBLISHED)
            getOption("M").assertLifecycleState(PUBLISHED)
        }
    }

    @Test
    fun `clears keepActivePastOrderByDate when converting product to IMMEDIATE - product level`() {
        val productWithKeepActive = productBuilderProvider.get()
            .setKeepActivePastOrderByDate(true)
            .setOrderByDate(clock.currentDateTime().plusDays(5).millis)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                expectedShipWindowDays = 5,
            )
            .build(brand)
        productWithKeepActive.assertLifecycleState(PUBLISHED)

        with(loadProduct(productWithKeepActive.token!!)) {
            assertThat(keepActivePastOrderByDate).isTrue()
            assertThat(getOption("S").stopSellingAt).isNull()
        }

        clock.advance(Duration.ofDays(16))
        runJob(listOf(productWithKeepActive.token!!.toToken()))

        // Product should be converted to IMMEDIATE with keepActivePastOrderByDate cleared
        val productAfter = loadProduct(productWithKeepActive.token!!)
        with(productAfter) {
            assertLifecycleState(PUBLISHED)
            assertThat(preorderable).isFalse()
            assertThat(keepActivePastOrderByDate).isNull()
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(0)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(1)
        }

        with(productAfter.getOption("S")) {
            assertLifecycleState(PUBLISHED)
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(stopSellingAt).isNull()
            assertThat(expectedShipDate).isNull()
        }
    }

    @Test
    fun `clears keepActivePastOrderByDate when converting mixed product to IMMEDIATE - option level`() {
        val mixedProductWithKeepActive = productBuilderProvider.get()
            .setKeepActivePastOrderByDate(true)
            .setOrderByDate(clock.currentDateTime().plusDays(5).millis)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                expectedShipWindowDays = 5,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = IMMEDIATE,
            )
            .build(brand)
        mixedProductWithKeepActive.assertLifecycleState(PUBLISHED)

        with(loadProduct(mixedProductWithKeepActive.token!!)) {
            assertThat(keepActivePastOrderByDate).isTrue()
            assertThat(getOption("S").stopSellingAt).isNull()
            assertThat(getOption("S").orderabilityType).isEqualTo(PREORDER)
            assertThat(getOption("M").orderabilityType).isEqualTo(IMMEDIATE)
        }

        clock.advance(Duration.ofDays(16))
        runJob(listOf(mixedProductWithKeepActive.token!!.toToken()))

        // Product should remain published with size S converted to IMMEDIATE and keepActivePastOrderByDate cleared
        val productAfter = loadProduct(mixedProductWithKeepActive.token!!)
        with(productAfter) {
            assertLifecycleState(PUBLISHED)
            assertThat(keepActivePastOrderByDate).isNull()
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(0)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(2)
        }

        with(productAfter.getOption("S")) {
            assertLifecycleState(PUBLISHED)
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(stopSellingAt).isNull()
            assertThat(expectedShipDate).isNull()
        }

        with(productAfter.getOption("M")) {
            assertLifecycleState(PUBLISHED)
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
        }
    }

    @Test
    fun `clears stopSellingAt when converting product with keepActivePastOrderByDate to IMMEDIATE - product level`() {
        val productWithKeepActive = productBuilderProvider.get()
            .setKeepActivePastOrderByDate(true)
            .setOrderByDate(clock.currentDateTime().plusDays(5).millis)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                expectedShipWindowDays = 5,
            )
            .build(brand)
        productWithKeepActive.assertLifecycleState(PUBLISHED)

        with(loadProduct(productWithKeepActive.token!!)) {
            assertThat(keepActivePastOrderByDate).isTrue()
            assertThat(getOption("S").stopSellingAt).isNull()
            assertThat(getOption("S").orderabilityType).isEqualTo(PREORDER)
        }

        clock.advance(Duration.ofDays(16))
        runJob(listOf(productWithKeepActive.token!!.toToken()))

        // Product should be converted to IMMEDIATE with keepActivePastOrderByDate and stopSellingAt both cleared
        val productAfter = loadProduct(productWithKeepActive.token!!)
        with(productAfter) {
            assertLifecycleState(PUBLISHED)
            assertThat(preorderable).isFalse()
            assertThat(keepActivePastOrderByDate).isNull() // Cleared during conversion
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(0)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(1)
        }

        with(productAfter.getOption("S")) {
            assertLifecycleState(PUBLISHED)
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(stopSellingAt).isNull() // Must remain null after conversion
            assertThat(expectedShipDate).isNull()
        }
    }

    @Test
    fun `clears stopSellingAt when converting mixed product with keepActivePastOrderByDate to IMMEDIATE - option level`() {
        val mixedProductWithKeepActive = productBuilderProvider.get()
            .setKeepActivePastOrderByDate(true)
            .setOrderByDate(clock.currentDateTime().plusDays(5).millis)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(10),
                expectedShipWindowDays = 5,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = IMMEDIATE,
            )
            .build(brand)
        mixedProductWithKeepActive.assertLifecycleState(PUBLISHED)

        with(loadProduct(mixedProductWithKeepActive.token!!)) {
            assertThat(keepActivePastOrderByDate).isTrue()
            assertThat(getOption("S").stopSellingAt).isNull()
            assertThat(getOption("S").orderabilityType).isEqualTo(PREORDER)
            assertThat(getOption("M").orderabilityType).isEqualTo(IMMEDIATE)
        }

        clock.advance(Duration.ofDays(16))
        runJob(listOf(mixedProductWithKeepActive.token!!.toToken()))

        // Product should remain published with size S converted to IMMEDIATE, all conflicting fields cleared
        val productAfter = loadProduct(mixedProductWithKeepActive.token!!)
        with(productAfter) {
            assertLifecycleState(PUBLISHED)
            assertThat(keepActivePastOrderByDate).isNull() // Cleared during conversion
            assertThat(productOrderabilityCounts!!.preorderableOptionsCount).isEqualTo(0)
            assertThat(productOrderabilityCounts!!.immediatelyOrderableOptionsCount).isEqualTo(2)
        }

        with(productAfter.getOption("S")) {
            assertLifecycleState(PUBLISHED)
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(stopSellingAt).isNull() // Must remain null after conversion
            assertThat(expectedShipDate).isNull()
        }

        with(productAfter.getOption("M")) {
            assertLifecycleState(PUBLISHED)
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
        }
    }

    @Test
    fun `populates the change source context with PRODUCT_MANAGEMENT_SYSTEM_SOURCE`() {
        val preorderProduct = productBuilderProvider.get()
            .makePreorderable(expectedShipDate = clock.currentDateTime().plusDays(5))
            .build(brand)

        productChangeSourceContext.reset()
        clock.advance(Duration.ofDays(6))

        runJob(listOf(preorderProduct.token!!.toToken()))

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.PRODUCT_MANAGEMENT_SYSTEM_SOURCE,
            null, // cleaned after update
        )
    }

    private fun assertHandlerDoesNotMutate(before: Product) {
        runJob(listOf(before.token!!.toToken()))
        assertThat(loadProduct(before.token!!)).isEqualTo(before)
    }

    private fun runJob(productTokens: List<Token<PRODUCT>>) {
        handler.handle(
            ExpiredProductPreorderDateJob(
                brandToken = brand.token,
                productTokens = productTokens,
                localeKey = null,
            ),
        )
    }

    private fun loadProduct(productToken: String): Product {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(ProductQueries.findByToken(session, productToken.toToken()))
        }
    }
}
