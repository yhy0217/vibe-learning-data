package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.inventory.task.BackorderedReactivationTask
import com.faire.catalogs.products.service.InternalProductManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.findPrice
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.ProductUpdate
import com.faire.product.addToVariationMap
import com.faire.product.assertLifecycleState
import com.faire.product.backorderProductWithOptions
import com.faire.product.blueOption
import com.faire.product.getOption
import com.faire.product.greenOption
import com.faire.product.redOption
import com.faire.proto.data.Product
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.Type.PREPACK
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogProductAndOptionBackorderNewStatesTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var internalProductManager: InternalProductManager

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `discontinuing an option makes the option NOT_FOR_SALE`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)

        serviceEventFixture.discontinueProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = setOf(product.redOption().token!!.toToken()),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED)
            blueOption().assertLifecycleState(PUBLISHED)
            redOption().assertLifecycleState(UNPUBLISHED)
        }
    }

    @Test
    @RunJobs
    fun `discontinuing a deleted option does nothing`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        brandUser.deleteProduct(product.token!!)

        with(brandUser.allProducts.single()) {
            assertLifecycleState(SOFT_DELETED)
            blueOption().assertLifecycleState(SOFT_DELETED)
            redOption().assertLifecycleState(SOFT_DELETED)
        }

        serviceEventFixture.discontinueProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = setOf(product.redOption().token!!.toToken()),
        )
    }

    @Test
    @RunJobs
    fun `backordering an option makes the option backordered`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7)

        serviceEventFixture.backorderProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = mapOf(product.redOption().token!!.toToken<PRODUCT_OPTION>() to backorderedDate),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED)
            blueOption().assertLifecycleState(PUBLISHED)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate.millis)
        }
    }

    @Test
    @RunJobs
    fun `backordering an option multiple times`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7)

        repeat(5) {
            serviceEventFixture.backorderProductOptions(
                brandToken = product.brandToken!!.toToken(),
                productToken = product.token!!.toToken(),
                options = mapOf(product.redOption().token!!.toToken<PRODUCT_OPTION>() to backorderedDate),
            )
        }

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED)
            blueOption().assertLifecycleState(PUBLISHED)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate.millis)
        }
    }

    @Test
    @RunJobs
    fun `backordering an option bumps the product's version`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7)

        val (productVersion, blueVersion, redVersion) = transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            Triple(
                dbProduct.version,
                dbProduct.getNonDeletedOptions().single { it.getUntranslatedName() == "blue" }.version,
                dbProduct.getNonDeletedOptions().single { it.getUntranslatedName() == "red" }.version,
            )
        }

        serviceEventFixture.backorderProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = mapOf(product.redOption().token!!.toToken<PRODUCT_OPTION>() to backorderedDate),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            blueOption().assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate.millis, OUT_OF_STOCK)
        }
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            assertThat(dbProduct.version).isEqualTo(productVersion + 1)
            assertThat(
                dbProduct.getNonDeletedOptions().single { it.getUntranslatedName() == "blue" }.version,
            ).isEqualTo(
                blueVersion,
            )
            assertThat(dbProduct.getNonDeletedOptions().single { it.getUntranslatedName() == "red" }.version).isEqualTo(
                redVersion + 1,
            )
        }
    }

    @Test
    @RunJobs
    fun `backordering an option invalidates the cached product`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7)

        val productVersion = product.version!!
        val redVersion = product.redOption().version!!
        val blueVersion = product.blueOption().version!!

        serviceEventFixture.backorderProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = mapOf(product.redOption().token!!.toToken<PRODUCT_OPTION>() to backorderedDate),
        )

        // We are relying on allProducts to load from the wire cache
        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED)
            assertThat(version).isEqualTo(productVersion + 1)
            blueOption().assertLifecycleState(PUBLISHED)
            assertThat(blueOption().version).isEqualTo(blueVersion)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate.millis)
            assertThat(redOption().version).isEqualTo(redVersion + 1)
        }
    }

    @Test
    @RunJobs
    fun `backordering the last active option backorders the product`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7)

        serviceEventFixture.backorderProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = mapOf(product.redOption().token!!.toToken<PRODUCT_OPTION>() to backorderedDate),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED)
            blueOption().assertLifecycleState(PUBLISHED)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate.millis)
        }

        serviceEventFixture.backorderProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = mapOf(product.blueOption().token!!.toToken<PRODUCT_OPTION>() to backorderedDate),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED, true, backorderedDate.millis)
            blueOption().assertLifecycleState(PUBLISHED, true, backorderedDate.millis)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate.millis)
        }
    }

    @Test
    @RunJobs
    fun `deactivating the last active option on a product with backordered options, backorders the product`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7)

        serviceEventFixture.backorderProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = mapOf(product.redOption().token!!.toToken<PRODUCT_OPTION>() to backorderedDate),
        )

        val partlyBackorderedProduct = brandUser.allProducts.single()

        with(partlyBackorderedProduct) {
            assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            blueOption().assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate.millis, OUT_OF_STOCK)
        }

        val backorderedProduct = brandUser.updateProduct(
            partlyBackorderedProduct.copy(
                options = listOf(
                    partlyBackorderedProduct.redOption(),
                    partlyBackorderedProduct.blueOption().copy(lifecycleState = UNPUBLISHED),
                ),
            ),
        ).product!!

        with(backorderedProduct) {
            assertLifecycleState(PUBLISHED, true, backorderedDate.millis, IN_STOCK)
            blueOption().assertLifecycleState(UNPUBLISHED, expectedBrandAvailability = IN_STOCK)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate.millis, OUT_OF_STOCK)
        }
    }

    // Tests for manipulating options on backordered products
    @Test
    fun `adding an active option to a backordered product activates the product`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7).millis
        val backorderedProduct = brandUser.updateProduct(
            product.backorderProductWithOptions(backorderedDate),
        ).product!!

        backorderedProduct.assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)

        val updatedProduct = brandUser.updateProduct(
            backorderedProduct
                .copy(
                    options = listOf(
                        ProductOption(
                            lifecycleState = PUBLISHED,
                            variations = listOf(ProductVariation("colour", "green")),
                            wholesalePriceCents = product.redOption()
                                .findPrice(ISO3166Alpha3.USA)
                                ?.wholesalePrice
                                ?.amountCents,
                            retailPriceCents = product.redOption()
                                .findPrice(ISO3166Alpha3.USA)
                                ?.retailPrice
                                ?.amountCents,
                        ),
                    ),
                )
                .addToVariationMap("colour", "green"),
        ).product!!

        updatedProduct.assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
    }

    @Test
    fun `activating an option on a backordered product activates the product`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7).millis
        val backorderedProduct = brandUser.updateProduct(
            product.backorderProductWithOptions(backorderedDate),
        ).product!!

        backorderedProduct.assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
        backorderedProduct.redOption().assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
        backorderedProduct.blueOption().assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)

        val updatedProduct = brandUser.updateProduct(
            backorderedProduct.copy(
                options = listOf(
                    backorderedProduct.redOption(),
                    backorderedProduct.blueOption().copy(
                        lifecycleState = PUBLISHED,
                        state = FOR_SALE,
                    ),
                ),
            ),
        ).product!!

        updatedProduct.assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
    }

    @Test
    @RunJobs
    fun `on a backordered product, allow adding an active option and activating the product in same request`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7).millis
        val backorderedProduct = brandUser.updateProduct(
            product.backorderProductWithOptions(backorderedDate),
        ).product!!

        brandUser.updateProduct(
            backorderedProduct
                .copy(
                    lifecycleState = PUBLISHED,
                    options = listOf(
                        ProductOption(
                            lifecycleState = PUBLISHED,
                            variations = listOf(ProductVariation("colour", "green")),
                            wholesalePriceCents = product.redOption()
                                .findPrice(ISO3166Alpha3.USA)
                                ?.wholesalePrice
                                ?.amountCents,
                            retailPriceCents = product.redOption()
                                .findPrice(ISO3166Alpha3.USA)
                                ?.retailPrice
                                ?.amountCents,
                        ),
                    ),
                )
                .addToVariationMap("colour", "green"),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            blueOption().assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
            greenOption().assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
        }
    }

    @Test
    fun `reactivate backordered product and option`() {
        val product = productBuilderProvider.get()
            .build(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7).millis
        brandUser.updateProduct(
            product.backorderProductWithOptions(backorderedDate),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
            options.single().assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
        }

        clock.advance(1, TimeUnit.DAYS)
        taskRunner.runTask<BackorderedReactivationTask>()
        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
            options.single().assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
        }

        clock.advance(9, TimeUnit.DAYS)

        taskRunner.runTask<BackorderedReactivationTask>()

        with(brandUser.allProducts.single()) {
            // After the product has been reactivated, we reset the backordered date.
            assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            options.single().assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
        }
    }

    @Test
    fun `reactivate backordered product with different option backorderDates`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)

        val backorderedDate7Red = clock.currentDateTime().plusDays(7).millis
        val backorderedDate14Blue = clock.currentDateTime().plusDays(14).millis

        brandUser.updateProduct(
            product.copy(
                lifecycleState = PUBLISHED,
                state = SALES_PAUSED,
                backorderedUntilDate = backorderedDate7Red,
                options = listOf(
                    product.redOption().copy(
                        lifecycleState = PUBLISHED,
                        state = SALES_PAUSED,
                        backorderedUntilDate = backorderedDate7Red,
                    ),
                    product.blueOption().copy(
                        lifecycleState = PUBLISHED,
                        state = SALES_PAUSED,
                        backorderedUntilDate = backorderedDate14Blue,
                    ),
                ),
            ),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED, true, backorderedDate7Red, OUT_OF_STOCK)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate7Red, OUT_OF_STOCK)
            blueOption().assertLifecycleState(PUBLISHED, true, backorderedDate14Blue, OUT_OF_STOCK)
        }

        clock.advance(1, TimeUnit.DAYS)
        taskRunner.runTask<BackorderedReactivationTask>()
        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED, true, backorderedDate7Red, OUT_OF_STOCK)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate7Red, OUT_OF_STOCK)
            blueOption().assertLifecycleState(PUBLISHED, true, backorderedDate14Blue, OUT_OF_STOCK)
        }

        clock.advance(9, TimeUnit.DAYS)
        taskRunner.runTask<BackorderedReactivationTask>()
        with(brandUser.allProducts.single()) {
            // After the product has been reactivated, we reset the backordered date.
            assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            redOption().assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            blueOption().assertLifecycleState(PUBLISHED, true, backorderedDate14Blue, OUT_OF_STOCK)
        }

        clock.advance(7, TimeUnit.DAYS)
        taskRunner.runTask<BackorderedReactivationTask>()
        with(brandUser.allProducts.single()) {
            // After the product has been reactivated, we reset the backordered date.
            assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            redOption().assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
            blueOption().assertLifecycleState(PUBLISHED, expectedBrandAvailability = IN_STOCK)
        }
    }

    @Test
    fun `backordering a product with different date from options ignores the product date`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)

        val backorderedDate7Red = clock.currentDateTime().plusDays(7).millis
        val backorderedDate10Product = clock.currentDateTime().plusDays(10).millis
        val backorderedDate14Blue = clock.currentDateTime().plusDays(14).millis

        brandUser.updateProduct(
            product.copy(
                lifecycleState = PUBLISHED,
                state = SALES_PAUSED,
                backorderedUntilDate = backorderedDate10Product,
                options = listOf(
                    product.redOption().copy(
                        lifecycleState = PUBLISHED,
                        state = SALES_PAUSED,
                        backorderedUntilDate = backorderedDate7Red,
                    ),
                    product.blueOption().copy(
                        lifecycleState = PUBLISHED,
                        state = SALES_PAUSED,
                        backorderedUntilDate = backorderedDate14Blue,
                    ),
                ),
            ),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED, true, backorderedDate7Red, OUT_OF_STOCK)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate7Red, OUT_OF_STOCK)
            blueOption().assertLifecycleState(PUBLISHED, true, backorderedDate14Blue, OUT_OF_STOCK)
        }
    }

    @Test
    fun `clearing a backorderedDate from an option`() {
        val product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7).millis
        val backorderedProduct = brandUser.updateProduct(
            product.backorderProductWithOptions(backorderedDate),
        ).product!!.toBrandProductUpdate()

        val updateProductRequest = ProductUpdate(
            backorderedProduct,
            listOf(),
            listOf(
                backorderedProduct.blueOption().copy(lifecycleState = UNPUBLISHED),
                backorderedProduct.redOption(),
            ),
            clearExpectedShipDate = false,
            clearOrderByDate = false,
        )

        transactor.callPrimary { session ->
            internalProductManager.updateProductInSessionInternal(session, updateProductRequest, ProductCreationSource.UNKNOWN)
        }

        with(brandUser.allProducts.single()) {
            assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
            redOption().assertLifecycleState(PUBLISHED, true, backorderedDate, OUT_OF_STOCK)
            blueOption().assertLifecycleState(UNPUBLISHED, expectedBrandAvailability = OUT_OF_STOCK)
        }
    }

    @Test
    @RunJobs
    fun `backordered ats product can be converted to preorder`() {
        var product = productBuilderProvider.createRedBlueProduct(brand)
        val backorderedDate = clock.currentDateTime().plusDays(7)
        serviceEventFixture.backorderProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = mapOf(product.redOption().token!!.toToken<PRODUCT_OPTION>() to backorderedDate),
        )

        product = brandUser.getProduct(product.token!!)
        assertThat(product.redOption().backorderedUntilDate).isEqualTo(backorderedDate.millis)

        val preorderProduct = brandUser.updateProduct(
            product.copy(
                name = "Preorder ${product.name}",
                preorderable = true,
                expectedShipDate = clock.currentDateTime().plusDays(5).millis,
                options = product.options.map { option ->
                    option.copy(
                        orderabilityType = ProductOption.OrderabilityType.PREORDER,
                        expectedShipDate = clock.currentDateTime().plusDays(5).millis,
                    )
                },
            ),
        ).product!!

        with(preorderProduct) {
            assertThat(preorderable).isTrue()
            assertThat(backorderedUntilDate).isNull()
            assertThat(redOption().backorderedUntilDate).isNull()
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
        }
    }

    @Test
    @RunJobs
    fun `backordering deactivates prepack`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .addVariations("Size", "S", "M", "L")
            .build(brand)

        val prepackCollection = brandUser.createOrUpdatePrepack(
            ProductCollection(
                name = "Test Prepack",
                brandToken = brand.token.id,
                state = ProductCollection.State.PUBLISHED,
                type = PREPACK,
                items = listOf(
                    ProductCollectionItem(
                        productOptionToken = product.getOption("S").token,
                        quantity = 1L,
                        productToken = product.token,
                    ),
                    ProductCollectionItem(
                        productOptionToken = product.getOption("M").token,
                        quantity = 2L,
                        productToken = product.token,
                    ),
                    ProductCollectionItem(
                        productOptionToken = product.getOption("L").token,
                        quantity = 1L,
                        productToken = product.token,
                    ),
                ),
            ),
        )

        // Verify that the prepack is published at first
        assertThat(prepackCollection.state).isEqualTo(ProductCollection.State.PUBLISHED)

        // Backorder one of the options in the prepack
        val backorderedDate = clock.currentDateTime().plusDays(7)
        serviceEventFixture.backorderProductOptions(
            brandToken = product.brandToken!!.toToken(),
            productToken = product.token!!.toToken(),
            options = mapOf(product.getOption("M").token!!.toToken<PRODUCT_OPTION>() to backorderedDate),
        )

        // Verify that the prepack is now deactivated after backorder
        val productResponse = brandUser.getProductResponse(product.token!!, includeInactivePrepacks = true)
        assertThat(productResponse.prePacks.keys).containsExactly(prepackCollection.token)
        assertThat(productResponse.prePacks.getValue(prepackCollection.token!!).state).isEqualTo(DRAFT)
    }
}

private fun Provider<ProductBuilder>.createRedBlueProduct(brand: BrandEvent): Product {
    return get()
        .setLifecycleState(PUBLISHED)
        .addVariations("colour", "red", "blue")
        .build(brand)
}
