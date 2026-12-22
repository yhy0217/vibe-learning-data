package com.faire.brand.promos

import com.faire.address.Country
import com.faire.common.DateTimes
import com.faire.common.toToken
import com.faire.layout.retailers.country
import com.faire.layout.retailers.hasActiveInsiderMembership
import com.faire.layout.retailers.lastOrderedAt
import com.faire.layout.retailers.retailerToken
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer

fun FaireFundedPromoService.FaireFundedPromoRetailer.Companion.fromRetailer(
    layoutRetailer: LayoutRetailer,
): FaireFundedPromoService.FaireFundedPromoRetailer {
    return FaireFundedPromoService.FaireFundedPromoRetailer(
        retailerToken = layoutRetailer.retailerToken()!!,
        lastOrderAt = layoutRetailer.lastOrderedAt(),
        country = layoutRetailer.country(),
        hasActiveMembership = layoutRetailer.hasActiveInsiderMembership(),
    )
}

fun FaireFundedPromoService.FaireFundedPromoBrand.Companion.fromBrand(
    brand: LayoutBrand,
): FaireFundedPromoService.FaireFundedPromoBrand {
    return FaireFundedPromoService.FaireFundedPromoBrand(
        brandToken = brand.token!!.toToken(),
        firstActiveAt = brand.firstActiveAt?.let { DateTimes.fromMillis(it) },
        numberOfStockists = brand.numberOfStockists ?: 0,
        shipsFromCountry = Country.from(brand.shipsFromCountry),
        basedIn = Country.from(brand.basedInCountry),
    )
}
