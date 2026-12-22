package com.faire.shop_integration.faire.brand

import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductVariation
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.retailers.internal_service.UpdateInternalProductPricesRequest
import com.faire.retailers.internal_service.UpdateInternalProductPricesRequest.InternalProductOptionPricesUpdate
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionDeleterTask
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionPullerTask
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerTask
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerTask
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterTask
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.faire.configureIndexedFaireProduct
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.atomic.AtomicInteger

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandShopifyIntegrationTestHelper @Inject internal constructor(
    private val brandFaireInternalClient: FakeBrandFaireInternalClient,
    private val taskRunner: TestTaskRunner,
    private val shopifyClient: FakeShopifyClient,
    private val productBuilderProvider: Provider<ProductBuilder>,
) : ResettableFake {
    // Not id, but helps identify our test products
    private val productIndexSeq = AtomicInteger(0)

    override fun reset() {
        productIndexSeq.set(0)
    }

    private fun nextProductIndex(): Int = productIndexSeq.getAndIncrement()

    fun seedSkuMatchedProducts(
        brandsPosTester: BrandsPosTester,
        numberOfProductPairs: Int,
        numberOfOptionPairsPerProduct: Int,
    ): SeededProducts {
        val shopifyClient = brandsPosTester.getShopifyClient()
        val newFaireProducts = mutableListOf<Product>()
        val newShopifyProducts = mutableListOf<ShopifyProduct>()

        repeat(numberOfProductPairs) {
            val productIndex = nextProductIndex()
            newFaireProducts.add(
                productBuilderProvider.get()
                    .configureIndexedFaireProduct(
                        productIndex = productIndex,
                        numberOfOptions = numberOfOptionPairsPerProduct,
                    )
                    .build(brandsPosTester.brandToken),
            )

            newShopifyProducts.add(
                shopifyClient.addProduct(
                    TestShopifyProductFactory.buildShopifyProduct(
                        productIndex = productIndex,
                        numberOfVariants = numberOfOptionPairsPerProduct,
                    ),
                ),
            )
        }

        runShopifySyncTasks(brandsPosTester)
        return SeededProducts(newFaireProducts, newShopifyProducts)
    }

    fun seedUnmatchedFaireProduct(brandToken: Token<BRAND>, numberOfOptions: Int = 1): Product {
        return productBuilderProvider.get()
            .configureIndexedFaireProduct(
                productIndex = nextProductIndex(),
                numberOfOptions = numberOfOptions,
            )
            .build(brandToken)
    }

    fun seedFaireProduct(
        brandToken: Token<BRAND>,
        name: String? = null,
        lifecycleState: Product.LifecycleState = UNPUBLISHED,
        options: List<FaireProductOptionSeed> = listOf(FaireProductOptionSeed()),
    ): Product {
        val builder = productBuilderProvider.get()
            .setLifecycleState(lifecycleState)
            .setUnitMultiplier(1L)
            .setImages(listOf())
        for (option in options) {
            builder.addProductOption(
                productVariants = option.variations,
                brandCode = option.brandCode,
            ) { this.lifecycleState = option.lifecycleState }
        }
        if (name != null) {
            builder.setName(name)
        }
        return builder.build(brandToken)
    }

    private fun runShopifySyncTasks(brandsPosTester: BrandsPosTester) {
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyProductDeleterTask>()
        taskRunner.runTask<ShopifyCollectionDeleterTask>()
        taskRunner.runTask<ShopifyLocationPullerTask>()
        taskRunner.runTask<ShopifyProductPullerTask>()
        taskRunner.runTask<ShopifyCollectionPullerTask>()
        taskRunner.runTask<ShopifyOrderPullerTask>()
    }

    fun addNewVariationToPosProductOptions(
        shopifyProductId: Long,
        variationName: String,
        variationValue: String,
    ) {
        val shopifyProduct = shopifyClient.getProductById(shopifyProductId)!!

        require(variationName !in shopifyProduct.options.map { it.name }) { "pos product already has the variation" }
        require(shopifyProduct.options.size < 3) { "pos product already has the max allowed variations" }

        val updatedShopifyProduct = shopifyProduct.copy(
            options = shopifyProduct.options + ShopifyProductOption(
                name = variationName,
                values = listOf(variationValue),
            ),
            variants = shopifyProduct.variants.map { variant ->
                if (variant.option2 == null) {
                    variant.copy(option2 = variationValue)
                } else {
                    variant.copy(option3 = variationValue)
                }
            },
        )

        shopifyClient.updateProduct(updatedShopifyProduct)
    }

    /**
     * Updates Faire product price for a single product option.
     *
     * @param productToken The Faire product token
     * @param optionToken The product option token
     * @param wholesaleCents The wholesale price in cents
     * @param retailCents The retail price in cents
     * @param currency The currency code (default: "USD")
     */
    fun updateFaireProductOptionPrice(
        productToken: Token<TokenType.PRODUCT>,
        optionToken: Token<TokenType.PRODUCT_OPTION>,
        wholesaleCents: Long,
        retailCents: Long,
        currency: String = "USD",
    ) {
        brandFaireInternalClient.updateProductPrices(
            productToken = productToken,
            updateInternalProductPricesRequest = UpdateInternalProductPricesRequest(
                optionPrices = mapOf(
                    optionToken.id to InternalProductOptionPricesUpdate(
                        prices = listOf(
                            InternalProductOption.Price(
                                wholesalePrice = FaireMoney(
                                    amountCents = wholesaleCents,
                                    currency = currency,
                                ),
                                retailPrice = FaireMoney(
                                    amountCents = retailCents,
                                    currency = currency,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }
}

internal data class FaireProductOptionSeed(
    val brandCode: String? = randomBrandCode(),
    val variations: List<ProductVariation> = listOf(),
    val lifecycleState: Product.LifecycleState = UNPUBLISHED,
)

internal data class SeededProducts(
    val faireProducts: List<Product>,
    val shopifyProducts: List<ShopifyProduct>,
)

private fun randomBrandCode(): String = "ABC-123 ${SecureRandomString.random(6)}"
