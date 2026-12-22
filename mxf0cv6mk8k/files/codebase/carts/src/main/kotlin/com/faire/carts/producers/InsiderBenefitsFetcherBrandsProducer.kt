package com.faire.carts.producers

import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InsiderBenefitsFetcherBrandsProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(cartBrands: Map<Token<BRAND>, CartBrand>): Map<Token<BRAND>, InsiderBenefitsFetcherBrand> {
        return cartBrands.mapValues { (_, cartBrand) -> cartBrand.toInsiderBenefitsFetcherBrand() }
    }
}
