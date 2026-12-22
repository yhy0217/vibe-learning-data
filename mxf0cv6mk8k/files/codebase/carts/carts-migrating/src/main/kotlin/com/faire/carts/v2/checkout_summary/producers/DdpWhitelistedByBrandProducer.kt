package com.faire.carts.v2.checkout_summary.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.DUTIES)
@Singleton
class DdpWhitelistedByBrandProducer @Inject internal constructor(
    private val ddpBrandEligibilityChecker: DdpBrandEligibilityChecker,
) : Producer {
    @Produces
    fun produce(brands: Map<Token<BRAND>, Brand>): Map<Token<BRAND>, Boolean> {
        return ddpBrandEligibilityChecker.areBrandsWhitelistedForDdp(brands.keys)
    }
}
