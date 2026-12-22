package com.faire.brand.restrictions

import com.faire.layout.retailers.bestAddressCountry
import com.faire.layout.retailers.bestAddressState
import com.faire.layout.retailers.country
import com.faire.layout.retailers.isFaireEmployeeRetailer
import com.faire.layout.retailers.lastOrderedAt
import com.faire.layout.retailers.retailerToken
import com.faire.proto.layout.LayoutRetailer

fun BrandRestrictions.BrandRestrictionsRetailer.Companion.fromLayoutRetailer(
    retailer: LayoutRetailer,
): BrandRestrictions.BrandRestrictionsRetailer {
    return BrandRestrictions.BrandRestrictionsRetailer(
        token = retailer.retailerToken(),
        bestAddressState = retailer.bestAddressState(),
        bestAddressCountry = retailer.bestAddressCountry(),
        country = retailer.country(),
        onlineOnly = retailer.isOnlineOnly,
        socialSeller = retailer.isSocialSeller,
        isReseller = retailer.isReseller,
        lastOrderAt = retailer.lastOrderedAt(),
        isConfirmedFaireEmployeeRetailer = retailer.identityConfirmed == true && retailer.isFaireEmployeeRetailer(),
    )
}
