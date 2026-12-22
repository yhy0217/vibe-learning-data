package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.HasEligibleInsiderMembership
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.retailers.insider.producers.CartsBrandInsiderBenefitsProducer
import com.faire.retailers.insider.producers.InsiderBenefitsServiceRetailerProducer

@Dependency(CartsBrandInsiderBenefitsProducer::class)
@Dependency(HasEligibleInsiderMembershipProducer::class, HasEligibleInsiderMembership::class)
@Dependency(InsiderBenefitsFetcherBrandsProducer::class)
@Dependency(InsiderBenefitsServiceRetailerProducer::class)
internal interface CompositeCartBrandInsiderBenefitsProducer : Producer {
    @Produces
    fun produces(
        cartBrands: Map<Token<BRAND>, CartBrand>,
        cartRetailer: CartRetailer,
    ): Map<Token<BRAND>, ApplicableMembershipBenefits>
}
