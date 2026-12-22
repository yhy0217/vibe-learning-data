package com.faire.layout.restrictions

import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsRetailer
import com.faire.common.toToken
import com.faire.layout.retailers.bestAddressCountry
import com.faire.layout.retailers.bestAddressState
import com.faire.layout.retailers.country
import com.faire.layout.retailers.isFaireEmployeeRetailer
import com.faire.layout.retailers.lastOrderedAt
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer

fun BrandRestrictionsBrand.Companion.fromLayoutBrand(
    brand: LayoutBrand,
): BrandRestrictionsBrand {
    return BrandRestrictionsBrand(
        token = brand.token!!.toToken(),
        forbidsSocialMediaOnlyRetailers = brand.forbidsSocialMediaOnlyRetailers == true,
        forbidsOnlineOnlyRetailers = brand.forbidsOnlineOnlyRetailers == true,
        forbidsBusinessUseBuyers = brand.forbidsBusinessUseBuyers == true,
        restrictedGeoConstraints = brand.restrictedGeoConstraints,
        forbiddenStates = brand.forbiddenStates,
        nonLocalizedName = brand.name!!,
    )
}

fun BrandRestrictionsRetailer.Companion.fromRetailer(
    retailer: LayoutRetailer,
): BrandRestrictionsRetailer {
    return BrandRestrictionsRetailer(
        token = retailer.token?.toToken(),
        bestAddressState = retailer.bestAddressState(),
        bestAddressCountry = retailer.bestAddressCountry(),
        country = retailer.country(),
        onlineOnly = retailer.isOnlineOnly == true,
        socialSeller = retailer.isSocialSeller == true,
        isReseller = retailer.isReseller,
        lastOrderAt = retailer.lastOrderedAt(),
        isConfirmedFaireEmployeeRetailer = retailer.identityConfirmed == true && retailer.isFaireEmployeeRetailer(),
    )
}
