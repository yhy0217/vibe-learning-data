package com.faire.product.internal

import com.faire.core.money.moneyOf
import com.faire.retailers.internal_service.InternalProductOption

internal fun constructSingleInternalPrice(
    wholesalePriceCents: Long,
    retailPriceCents: Long,
    currency: String,
): List<InternalProductOption.Price> {
    return listOf(
        InternalProductOption.Price(
            wholesalePrice = moneyOf(wholesalePriceCents, currencyCode = currency),
            retailPrice = moneyOf(retailPriceCents, currencyCode = currency),
        ),
    )
}
