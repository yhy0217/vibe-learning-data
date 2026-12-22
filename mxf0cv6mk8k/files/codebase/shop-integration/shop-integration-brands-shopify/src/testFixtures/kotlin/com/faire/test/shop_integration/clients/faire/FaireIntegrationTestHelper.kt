package com.faire.test.shop_integration.clients.faire

import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.applyIfNotNull
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider

internal fun ProductBuilder.configureIndexedFaireProduct(
    productIndex: Int,
    numberOfOptions: Int = 1,
    unitMultiplier: Long = 1L,
): ProductBuilder {
    setName("Faire Product - $productIndex")
    setLifecycleState(PUBLISHED)
    setUnitMultiplier(unitMultiplier)
    setImages(listOf())
    repeat(numberOfOptions) { index ->
        addProductOption(
            productVariants = listOf(
                ProductVariation(name = "Option1", value_ = "OptionValue $productIndex.$index"),
            ),
            brandCode = "sku-$productIndex.$index",
        ) {
            lifecycleState = PUBLISHED
        }
    }
    return this
}

internal fun ProductBuilder.uniqueOptionBrandCode(): String = "ABC-123 ${SecureRandomString.random(6)}"

internal fun ProductBuilder.configureFaireProduct(
    name: String? = null,
    productLifecycleState: LifecycleState = UNPUBLISHED,
    optionLifecycleState: LifecycleState = productLifecycleState,
    optionBrandCode: String? = null,
    unitMultiplier: Long? = 1L,
): ProductBuilder {
    applyIfNotNull(name) { setName(it) }
    setLifecycleState(productLifecycleState)
    applyIfNotNull(unitMultiplier) { setUnitMultiplier(it) }
    setImages(listOf())
    addProductOption(
        productVariants = listOf(),
        brandCode = optionBrandCode,
    ) {
        lifecycleState = optionLifecycleState
    }
    return this
}

internal fun Provider<ProductBuilder>.buildConfiguredFaireProduct(brandToken: Token<BRAND>): Product {
    val productBuilder = get()
    return productBuilder
        .configureFaireProduct(optionBrandCode = productBuilder.uniqueOptionBrandCode())
        .build(brandToken)
}
