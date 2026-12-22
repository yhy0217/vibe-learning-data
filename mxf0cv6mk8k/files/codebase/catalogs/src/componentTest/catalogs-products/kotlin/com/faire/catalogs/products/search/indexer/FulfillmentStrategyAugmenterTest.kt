package com.faire.catalogs.products.search.indexer

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentStrategyService
import com.faire.catalogs.products.search.indexer.service.FulfillmentStrategyAugmenter
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProductOption
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object FulfillmentStrategyAugmenterTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

/**
 * Component test for [FulfillmentStrategyAugmenter]: exercises the real fulfillment-strategy Yawn query
 * against a persisted product. The augmenter opens its own read session, so [FulfillmentStrategyAugmenter.augment]
 * is called without a caller-supplied transaction.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class FulfillmentStrategyAugmenterTest {
    @MiskTestModule
    private val module = FulfillmentStrategyAugmenterTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var fulfillmentStrategyService: ProductOptionFulfillmentStrategyService

    @Inject
    private lateinit var augmenter: FulfillmentStrategyAugmenter

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `overwrites option fulfillment strategies from the database`() {
        val product = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        val fulfilledByFaireOptionToken = product.options[0].token!!
        val defaultOptionToken = product.options[1].token!!

        setFulfillmentStrategy(fulfilledByFaireOptionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)

        val augmented = augmenter.augment(
            listOf(baselineIndexedProduct(product.token!!, listOf(fulfilledByFaireOptionToken, defaultOptionToken))),
        ).single()

        val fulfilledByFaireOption = augmented.options.single { it.token == fulfilledByFaireOptionToken }
        assertThat(fulfilledByFaireOption.fulfillmentStrategy)
            .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE.name)
        // An option without a strategy row keeps the FULFILLED_BY_BRAND default.
        val defaultOption = augmented.options.single { it.token == defaultOptionToken }
        assertThat(defaultOption.fulfillmentStrategy)
            .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name)
    }

    private fun setFulfillmentStrategy(
        optionToken: String,
        strategy: ProductOptionFulfillmentStrategy,
    ) {
        fulfillmentStrategyService.updateFulfillmentStrategies(
            listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = optionToken,
                    fulfillmentStrategy = strategy,
                ),
            ),
        )
    }

    private fun baselineIndexedProduct(
        productToken: String,
        optionTokens: List<String>,
    ): IndexedProduct {
        return IndexedProduct(
            token = productToken,
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            brandToken = brand.token.id,
            webBridgeImportJobToken = null,
            productCreatedAt = 0L,
            productUpdatedAt = 0L,
            expectedShipDate = null,
            name = "Test Product",
            taxonomyTypeToken = null,
            brandProductTags = listOf(),
            totalOnHandQuantity = null,
            listingQualityIssues = listOf(),
            listingQualityRecommendations = listOf(),
            backorderable = false,
            preorderable = false,
            options = optionTokens.map { optionToken ->
                IndexedProductOption(
                    token = optionToken,
                    name = "Option $optionToken",
                    sku = null,
                    expectedShipDate = null,
                    expectedShipWindowDays = null,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name,
                )
            },
        )
    }
}
