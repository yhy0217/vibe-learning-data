package com.faire.carts.actions

import com.faire.carts.v2.CartRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.getLatestMembership
import com.faire.retailers.insider.hasFreeShippingOnEverything

internal fun CoreInsiderBenefitService.InsiderBenefitServiceRetailer.Companion.fromRetailer(
    retailer: CartRetailer,
): CoreInsiderBenefitService.InsiderBenefitServiceRetailer {
    val latestMembership = retailer.insiderMemberships.getLatestMembership()

    return CoreInsiderBenefitService.InsiderBenefitServiceRetailer(
        token = retailer.token,
        stateForInsider = retailer.bestLocation?.state?.name ?: retailer.insiderExperimentState,
        latestMembershipVersion = latestMembership?.membershipVersion,
        latestMembershipState = latestMembership?.state,
        latestMembershipFreeShippingAll = latestMembership?.hasFreeShippingOnEverything() == true,
        country = retailer.country.name,
        shippingCountry = retailer.shippingCountry?.name,
    )
}
