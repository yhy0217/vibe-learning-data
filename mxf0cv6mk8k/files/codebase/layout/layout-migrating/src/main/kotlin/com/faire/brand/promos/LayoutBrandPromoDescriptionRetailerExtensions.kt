package com.faire.brand.promos

import com.faire.layout.retailers.country
import com.faire.layout.retailers.retailerToken
import com.faire.proto.layout.LayoutRetailer

fun BrandPromoDescriptions.BrandPromoDescriptionsRetailer.Companion.fromLayoutRetailer(
    layoutRetailer: LayoutRetailer,
): BrandPromoDescriptions.BrandPromoDescriptionsRetailer {
    return BrandPromoDescriptions.BrandPromoDescriptionsRetailer(
        token = layoutRetailer.retailerToken()!!,
        country = layoutRetailer.country(),
        lastOrderAt = layoutRetailer.lastOrderedAtMillis,
    )
}
