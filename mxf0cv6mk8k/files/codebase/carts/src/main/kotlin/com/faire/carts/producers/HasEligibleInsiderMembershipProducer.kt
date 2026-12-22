package com.faire.carts.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderEligibilityService
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer that determines if a retailer has eligible insider membership
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class HasEligibleInsiderMembershipProducer @Inject internal constructor(
    private val insiderEligibilityService: CoreInsiderEligibilityService,
) : Producer {
    @Produces
    fun produces(insiderRetailer: InsiderBenefitServiceRetailer?): Boolean {
        if (insiderRetailer == null) return false
        return insiderRetailer.hasActiveMembership() ||
            insiderEligibilityService.hasEligibleMembership(insiderRetailer.token)
    }
}
