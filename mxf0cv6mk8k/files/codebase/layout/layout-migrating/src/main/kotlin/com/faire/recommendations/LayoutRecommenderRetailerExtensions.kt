package com.faire.recommendations

import com.faire.address.Country
import com.faire.address.LatLong
import com.faire.address.LegacyStateOrProvince
import com.faire.common.DateTimes
import com.faire.common.toToken
import com.faire.layout.retailers.isFaireEmployeeRetailer
import com.faire.proto.layout.LayoutRetailer

fun RecommenderRetailer.Companion.fromLayoutRetailer(retailer: LayoutRetailer): RecommenderRetailer {
    return RecommenderRetailer(
        token = retailer.token!!.toToken(),
        name = retailer.name.orEmpty(),
        identityConfirmed = retailer.identityConfirmed == true,
        country = Country.valueOf(retailer.countryCode!!),
        lastOrderAt = retailer.lastOrderedAtMillis?.let { DateTimes.fromMillis(it) },
        activeCartToken = retailer.activeCartToken?.toToken(),
        bestAddress = RecommenderRetailer.BestAddress(
            state = LegacyStateOrProvince.from(retailer.bestAddressStateCode),
            country = Country.from(retailer.bestAddressCountryCode),
            postalCode = retailer.bestAddressPostalCode,
            latLong = if (retailer.bestAddressLatitude == null || retailer.bestAddressLongitude == null) {
                null
            } else {
                LatLong(retailer.bestAddressLatitude, retailer.bestAddressLongitude)
            },
        ),
        isOnlineOnly = retailer.isOnlineOnly == true,
        isSocialSeller = retailer.isSocialSeller == true,
        isReseller = retailer.isReseller,
        isFaireEmployeeRetailer = retailer.isFaireEmployeeRetailer(),
        stateForInsider = retailer.stateForInsider,
        latestMembershipVersion = retailer.latestMembershipVersion,
        latestMembershipState = retailer.latestMembershipState,
        latestMembershipFreeShippingAll = retailer.latestMembershipFreeShippingAll == true,
        createdAt = retailer.createdAtMillis?.let { DateTimes.fromMillis(it) },
    )
}
