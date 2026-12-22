package com.faire.carts.update

import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbCartItem
import com.faire.proto.carts.BrandCart

internal fun DbCartItem.toBrandCartDataCalculatorCartItem(): BrandCartDataCalculator.CartItem {
    return BrandCartDataCalculator.CartItem(
        token = token,
        brandToken = brandToken,
        savedForLater = savedForLater,
        totalPriceConversionData = toCartItemForTotalPriceConversion(),
    )
}

internal fun DbBrandCart.toBrandCartState(): BrandCartDataCalculator.BrandCartState {
    return BrandCartDataCalculator.BrandCartState(
        brandCartToken = token,
        brandToken = brandToken,
        savedForLater = state == BrandCart.State.SAVED_FOR_LATER,
        lastUpdatedByRetailerAt = lastUpdatedByRetailerAt,
    )
}
