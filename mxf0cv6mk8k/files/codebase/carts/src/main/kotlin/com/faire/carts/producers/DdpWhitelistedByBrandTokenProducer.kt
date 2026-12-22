package com.faire.carts.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.DUTIES)
@Singleton
internal class DdpWhitelistedByBrandTokenProducer @Inject internal constructor(
    private val ddpBrandEligibilityChecker: DdpBrandEligibilityChecker,
) : Producer {
    @Produces
    fun produces(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        return ddpBrandEligibilityChecker.areBrandsWhitelistedForDdp(brandTokens)
    }
}
