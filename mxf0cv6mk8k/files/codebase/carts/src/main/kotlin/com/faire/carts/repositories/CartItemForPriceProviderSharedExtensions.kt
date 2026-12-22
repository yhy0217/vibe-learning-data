package com.faire.carts.repositories

import com.faire.carts.pricing.CartItemForPriceProvider
import com.faire.carts.pricing.ProductOptionForPriceProvider
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.validators.CartItemForValidation
import com.faire.carts.validators.ProductOptionForValidation

fun CartItemForValidation.toCartItemForPriceProvider(): CartItemForPriceProvider {
    return CartItemForPriceProvider(
        token = token,
        productOption = productOption.toProductOptionForPriceProvider(),
        appliedCustomizations = appliedCustomizations,
    )
}

fun ProductOptionForValidation.toProductOptionForPriceProvider(): ProductOptionForPriceProvider {
    return ProductOptionForPriceProvider(
        token = token,
        brandToken = brandToken,
        prices = prices,
    )
}

internal fun CartProductOptionForCartUpdate.toProductOptionForPriceProvider(): ProductOptionForPriceProvider {
    return ProductOptionForPriceProvider(
        token = token,
        brandToken = brandToken,
        prices = prices,
    )
}
