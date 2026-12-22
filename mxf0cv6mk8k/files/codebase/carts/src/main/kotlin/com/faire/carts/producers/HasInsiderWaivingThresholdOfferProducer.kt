package com.faire.carts.producers

import com.faire.carts.v2.CartRetailer
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer.InsiderMembershipState.ACTIVE
import com.faire.proto.data.Retailer.InsiderMembershipState.ELIGIBLE
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.offers.waived_threshold.WaivedThresholdOfferChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class HasInsiderWaivingThresholdOfferProducer @Inject constructor(
    private val waivedThresholdOfferChecker: WaivedThresholdOfferChecker,
    private val coreInsiderMembershipStateService: CoreInsiderMembershipStateService,
) : Producer {
    @Produces
    fun produce(retailer: CartRetailer, sessionData: SessionData): Boolean {
        val membershipState = coreInsiderMembershipStateService.getInsiderMembershipStateForRetailer(
            retailerToken = retailer.token,
            insiderMemberships = retailer.insiderMemberships,
        )
        if (membershipState != ELIGIBLE && membershipState != ACTIVE) return false

        return waivedThresholdOfferChecker.hasOffer(sessionData.retailerToken!!)
    }
}
