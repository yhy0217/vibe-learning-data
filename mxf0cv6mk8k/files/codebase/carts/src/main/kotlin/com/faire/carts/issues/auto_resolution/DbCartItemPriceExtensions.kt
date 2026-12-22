package com.faire.carts.issues.auto_resolution

import com.faire.carts.persistence.DbCartItem
import com.faire.carts.pricing.CartItemForPriceProvider
import com.faire.core.cache.WireAdapter

internal fun DbCartItem.toCartItemForPriceProvider(wireAdapter: WireAdapter): CartItemForPriceProvider {
    return CartItemForPriceProvider(
        token = token,
        productOption = productOption.toProductOptionForPriceProvider(
            wireAdapter = wireAdapter,
        ),
        appliedCustomizations = appliedCustomizations.map { it.toCartProductCustomization(wireAdapter) },
    )
}
