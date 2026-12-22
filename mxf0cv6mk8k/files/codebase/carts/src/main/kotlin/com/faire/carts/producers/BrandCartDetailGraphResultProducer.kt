package com.faire.carts.producers

import com.faire.carts.BrandCartDetails
import com.faire.carts.producers.qualifiers.BrandCartDetailsComparisonCompleted
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandCartDetailGraphResultProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        @ComputedBrandCartDetails computedBrandCartDetailsByToken: Map<Token<BRAND_CART>, BrandCartDetails>,
        @Suppress("UNUSED_PARAMETER") @BrandCartDetailsComparisonCompleted brandCartDetailsComparisonCompleted: Boolean,
    ): BrandCartDetailsGraphResult {
        return BrandCartDetailsGraphResult(computedDetailsByBrandCartToken = computedBrandCartDetailsByToken)
    }
}
