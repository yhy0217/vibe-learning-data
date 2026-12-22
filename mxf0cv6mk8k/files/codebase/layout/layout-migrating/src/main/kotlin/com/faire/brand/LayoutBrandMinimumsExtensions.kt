package com.faire.brand

import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.layout.retailers.bestAddressState
import com.faire.layout.retailers.country
import com.faire.layout.retailers.retailerToken
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer

fun BrandMinimums.BrandMinimumsRetailer.Companion.fromRetailer(
    layoutRetailer: LayoutRetailer,
): BrandMinimums.BrandMinimumsRetailer {
    return BrandMinimums.BrandMinimumsRetailer(
        token = layoutRetailer.retailerToken()!!,
        orderMinimumOverrides = listOf(),
        country = layoutRetailer.country(),
        state = layoutRetailer.bestAddressState(),
        lastOrderAt = layoutRetailer.lastOrderedAtMillis,
        prioritizeReorderMin = false,
    )
}

fun BrandMinimums.BrandMinimumsBrand.Companion.fromLayoutBrand(
    brand: LayoutBrand,
): BrandMinimums.BrandMinimumsBrand {
    return BrandMinimums.BrandMinimumsBrand(
        token = brand.token!!.toToken(),
        firstOrderMinimumAmountCents = brand.firstOrderMinimumAmount?.amountCents,
        reorderMinimumAmountCents = brand.reorderMinimumAmount?.amountCents,
        minimums = brand.minimums,
        shopCurrency = brand.shopCurrency?.toJodaCurrencyUnit(),
    )
}
