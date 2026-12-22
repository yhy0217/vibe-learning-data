package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedForRetailerZipcode
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandRestrictedForRetailerZipcodeBatchProducer @Inject constructor() : Producer {
    @Produces
    @BrandRestrictedForRetailerZipcode
    fun produces(
        brandTokens: List<Token<BRAND>>,
        blockedBrands: BlockedBrands,
    ): Map<Token<BRAND>, Boolean> {
        return brandTokens.associateWith { it in blockedBrands.zipCodeBlocked }
    }
}
