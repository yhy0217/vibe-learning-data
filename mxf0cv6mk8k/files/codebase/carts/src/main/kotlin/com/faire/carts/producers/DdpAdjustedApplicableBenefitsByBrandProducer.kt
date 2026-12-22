package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.DdpWhitelistedByBrandToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.protos.withoutInsiderDutiesBenefits
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Strips insider free-duties benefits for brands that are DDP-whitelisted, since DDP only changes
 * who pays duties upfront. Insider free shipping and its thresholds are preserved.
 */
@Singleton
internal class DdpAdjustedApplicableBenefitsByBrandProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        @DdpWhitelistedByBrandToken ddpWhitelistedByBrandToken: Map<Token<BRAND>, Boolean>,
    ): Map<Token<BRAND>, ApplicableMembershipBenefits> {
        return applicableBenefitsByBrand.mapValues { (brandToken, benefits) ->
            if (ddpWhitelistedByBrandToken[brandToken] == true) {
                benefits.withoutInsiderDutiesBenefits()
            } else {
                benefits
            }
        }
    }
}
