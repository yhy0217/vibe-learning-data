package com.faire.carts

import com.faire.carts.replication.ProductEventConsumer
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.time.Clock
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductDbSeeder @Inject internal constructor(
    private val productEventConsumer: ProductEventConsumer,
    private val clock: Clock,
) {
    fun seedOpenSizingProduct(brandToken: Token<BRAND> = Token.generate()): Token<PRODUCT> {
        return seed(brandToken = brandToken, perStyleMinOrderQuantity = 1L)
    }

    fun seedRegularProduct(brandToken: Token<BRAND> = Token.generate()): Token<PRODUCT> {
        return seed(brandToken = brandToken, perStyleMinOrderQuantity = 0L)
    }

    fun seed(
        brandToken: Token<BRAND> = Token.generate(),
        perStyleMinOrderQuantity: Long = 0L,
        customizations: List<ProductEvent.Customization> = listOf(),
        productToken: Token<PRODUCT> = Token.generate(),
        version: Long = 0L,
    ): Token<PRODUCT> {
        productEventConsumer.consumeBatch(
            listOf(
                ProductEvent(
                    token = productToken,
                    version = version,
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    state = Product.State.FOR_SALE,
                    createdAt = clock.currentDateTime(),
                    brandToken = brandToken,
                    preorderable = false,
                    bestImage = null,
                    score = 0L,
                    makerBestSeller = false,
                    taxonomyTypeToken = null,
                    name = "Test Product",
                    description = null,
                    machineTranslatedEnglishName = null,
                    machineTranslatedEnglishDescription = null,
                    madeInCountry = null,
                    hasActiveCustomizations = customizations.any { it.active },
                    firstPurchasableAt = null,
                    backorderedUntilDate = null,
                    expectedShipDate = null,
                    expectedShipWindowDays = null,
                    minOrderQuantity = 1L,
                    perStyleMinOrderQuantity = perStyleMinOrderQuantity,
                    unitMultiplier = 1L,
                    allowSalesWhenOutOfStock = false,
                    customizations = customizations,
                    testerPrices = listOf(),
                    nonReturnableReason = null,
                    custom = false,
                    merchandisingType = Product.MerchandisingType.REGULAR,
                ),
            ),
        )
        return productToken
    }
}
