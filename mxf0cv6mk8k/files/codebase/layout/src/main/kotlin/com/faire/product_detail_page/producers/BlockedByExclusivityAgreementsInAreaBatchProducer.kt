package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.BlockedByExclusivityAgreementsInArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BlockedByExclusivityAgreementsInAreaBatchProducer @Inject constructor() : Producer {
    @Produces
    @BlockedByExclusivityAgreementsInArea
    fun produces(
        brandTokens: List<Token<BRAND>>,
        blockedBrands: BlockedBrands,
    ): Map<Token<BRAND>, Boolean> {
        return brandTokens.associateWith { it in blockedBrands.areaBlocked }
    }
}
