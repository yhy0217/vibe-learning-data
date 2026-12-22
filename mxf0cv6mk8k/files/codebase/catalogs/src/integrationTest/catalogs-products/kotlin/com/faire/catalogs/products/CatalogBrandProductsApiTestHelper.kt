package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.applyIf
import com.faire.common.applyIfNotNull
import com.faire.core.event.ServiceEventFixture
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.GetBrandProductsRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.AbstractMapAssert
import org.assertj.core.api.Assertions.entry
import org.joda.time.DateTime

/**
 * Test helper for CatalogBrandProductsApi integration tests.
 *
 * Provides common product creation helpers and assertion utilities.
 * The brand and user testers should be created by the test class and passed in via the factory.
 */
internal class CatalogBrandProductsApiTestHelper(
    private val brand: BrandEvent,
    private val brandUser: BrandUserTester,
    private val clock: TestClock,
    private val productBuilderProvider: Provider<ProductBuilder>,
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun createActiveProduct(
        preorderable: Boolean = false,
        expectedShipDate: DateTime = clock.currentDateTime().plusDays(30),
        taxonomyType: String? = null,
        redOptionAvailableUnits: Long = 10L,
        blueOptionAvailableUnits: Long = 10L,
        index: Int,
        brandCode: String? = null,
    ): Product {
        val product = productBuilderProvider.get()
            .setName("Active $index")
            .setLifecycleState(PUBLISHED)
            .applyIf(preorderable) { makePreorderable(expectedShipDate = expectedShipDate) }
            .applyIfNotNull(taxonomyType) { setTaxonomyType(it) }
            .addProductOptions(
                ProductOption(
                    availableUnits = redOptionAvailableUnits,
                    variations = listOf(ProductVariation("color", "red")),
                    wholesalePriceCents = 10_00L,
                    retailPriceCents = 20_00L,
                    brandCode = brandCode,
                ),
                ProductOption(
                    availableUnits = blueOptionAvailableUnits,
                    variations = listOf(ProductVariation("color", "blue")),
                    wholesalePriceCents = 10_00L,
                    retailPriceCents = 20_00L,
                    brandCode = brandCode,
                ),
            )
            .build(brand)

        product.assertLifecycleState(PUBLISHED)

        return product
    }

    fun createBackorderedProduct(): Product {
        val backorderedDateMillis = clock.currentDateTime().plusDays(20).millis

        val product = brandUser.createProduct(
            productTemplate(name = "Backordered", lifecycleState = PUBLISHED).let { product ->
                product.copy(
                    options = product.options.map { option ->
                        option.copy(
                            state = SALES_PAUSED,
                            backorderedUntilDate = backorderedDateMillis,
                        )
                    },
                )
            },
        ).product!!

        product.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = backorderedDateMillis)

        return product
    }

    fun createDraftProduct(
        preorderable: Boolean = false,
        expectedShipDate: DateTime = clock.currentDateTime().plusDays(30),
        taxonomyType: String? = null,
        redOptionAvailableUnits: Long = 10L,
        blueOptionAvailableUnits: Long = 10L,
        index: Int,
        brandCode: String? = null,
    ): Product {
        val product = productBuilderProvider.get()
            .setName("Draft $index")
            .setLifecycleState(DRAFT)
            .applyIf(preorderable) { makePreorderable(expectedShipDate = expectedShipDate) }
            .applyIfNotNull(taxonomyType) { setTaxonomyType(it) }
            .addProductOptions(
                ProductOption(
                    availableUnits = redOptionAvailableUnits,
                    variations = listOf(ProductVariation("color", "red")),
                    wholesalePriceCents = 10_00L,
                    retailPriceCents = 20_00L,
                    brandCode = brandCode,
                ),
                ProductOption(
                    availableUnits = blueOptionAvailableUnits,
                    variations = listOf(ProductVariation("color", "blue")),
                    wholesalePriceCents = 10_00L,
                    retailPriceCents = 20_00L,
                    brandCode = brandCode,
                ),
            )
            .build(brand)

        product.assertLifecycleState(DRAFT)

        return product
    }

    fun createInactiveProduct(): Product {
        val product = productBuilderProvider.get()
            .setName("Inactive")
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        product.assertLifecycleState(UNPUBLISHED)

        return product
    }

    fun createOutOfStockProduct(): Product {
        val product = brandUser.createProduct(
            productTemplate(name = "Out of Stock", lifecycleState = PUBLISHED).let { product ->
                product.copy(
                    options = product.options.map { option ->
                        option.copy(availableUnits = -1)
                    },
                )
            },
        ).product!!

        product.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = null)

        return product
    }

    fun productTemplate(
        name: String,
        lifecycleState: Product.LifecycleState,
        brandToken: String = brand.token.id,
    ): Product {
        return Product(
            brandToken = brandToken,
            name = name,
            lifecycleState = lifecycleState,
            variationMap = ProductVariationMap(),
            images = listOf(Image(url = "http://test.jpg")),
            unitMultiplier = 1,
            minOrderQuantity = 1,
            options = listOf(
                ProductOption(
                    lifecycleState = lifecycleState,
                    variations = listOf(),
                    wholesalePriceCents = 100L,
                    retailPriceCents = 200L,
                ),
            ),
            taxonomyType = serviceEventFixture.fakeTaxonomyType().takeIf { lifecycleState == PUBLISHED },
        )
    }

    class Factory @Inject internal constructor(
        private val clockProvider: Provider<TestClock>,
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val serviceEventFixtureProvider: Provider<ServiceEventFixture>,
    ) {
        fun create(
            brand: BrandEvent,
            brandUser: BrandUserTester,
        ): CatalogBrandProductsApiTestHelper {
            return CatalogBrandProductsApiTestHelper(
                brand = brand,
                brandUser = brandUser,
                clock = clockProvider.get(),
                productBuilderProvider = productBuilderProvider,
                serviceEventFixture = serviceEventFixtureProvider.get(),
            )
        }
    }
}

/**
 * Extension function to assert total result counts by state category.
 *
 * Uses soft assertions to collect all failures and report them together,
 * making it easier to see all mismatches at once rather than one at a time.
 */
internal fun AbstractMapAssert<*, out Map<String, Long>, String, Long>.assertTotalResultsCounts(
    draft: Long = 0,
    active: Long = 0,
    inactive: Long = 0,
    outOfStock: Long = 0,
    backordered: Long = 0,
) {
    containsOnly(
        entry(GetBrandProductsRequest.StateCategory.DRAFT.name, draft),
        entry(GetBrandProductsRequest.StateCategory.ACTIVE.name, active),
        entry(GetBrandProductsRequest.StateCategory.INACTIVE.name, inactive),
        entry(GetBrandProductsRequest.StateCategory.OUT_OF_STOCK.name, outOfStock),
        entry(GetBrandProductsRequest.StateCategory.BACKORDERED.name, backordered),
        entry(GetBrandProductsRequest.StateCategory.PUBLISHED.name, active + outOfStock + backordered),
        entry(GetBrandProductsRequest.StateCategory.UNPUBLISHED.name, inactive),
    )
}
