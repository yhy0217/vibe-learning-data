package com.faire.carts.issues

import com.faire.proto.product.PriceRegion

internal data class CartItemIssuePriceChange(
    val priceRegion: PriceRegion,
    val oldRow: CartItemIssuePriceRow?,
    val newRow: CartItemIssuePriceRow?,
)

internal data class CartItemIssuePriceRow(
    val wholesaleCents: Long?,
    val retailCents: Long?,
    val currencyCode: String?,
)

internal data class CartItemIssueInventoryChange(
    val oldAvailableUnits: Long?,
    val newAvailableUnits: Long?,
)
