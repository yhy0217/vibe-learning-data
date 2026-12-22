package com.faire.layout_compiler.product_tiles.adapters

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.layout.LayoutBrand
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.fromBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Convert brand to InsiderBenefitsFetcherBrand.
 */
@Singleton
@RunOnRequestThread
class InsiderBenefitsFetcherBrandsProducer @Inject constructor() : Producer {
    @Produces
    fun produce(layoutBrands: List<LayoutBrand>): Map<Token<BRAND>, InsiderBenefitsFetcherBrand> {
        return layoutBrands.associate { it.token!!.toToken<BRAND>() to InsiderBenefitsFetcherBrand.fromBrand(it) }
    }
}
