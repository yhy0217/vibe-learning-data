package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.Membership
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer

internal object InsiderBenefitServiceRetailerFixture {
    fun create(
        token: Token<RETAILER> = Token.generate(),
        stateForInsider: String? = "CA",
        latestMembershipState: Membership.State? = Membership.State.ACTIVE,
        latestMembershipVersion: Long? = 1L,
        latestMembershipFreeShippingAll: Boolean = true,
        country: String? = "USA",
        shippingCountry: String? = "USA",
    ): InsiderBenefitServiceRetailer {
        return InsiderBenefitServiceRetailer(
            token = token,
            stateForInsider = stateForInsider,
            latestMembershipState = latestMembershipState,
            latestMembershipVersion = latestMembershipVersion,
            latestMembershipFreeShippingAll = latestMembershipFreeShippingAll,
            country = country,
            shippingCountry = shippingCountry,
        )
    }
}
