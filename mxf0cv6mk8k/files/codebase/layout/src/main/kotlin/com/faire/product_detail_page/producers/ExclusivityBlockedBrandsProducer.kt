package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.exclusivity.ExclusivityAreaBlockCalculator
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.layout.exclusivity.getBlockedBrandsOrRecordUnresolved
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ExclusivityBlockedBrandsProducer @Inject constructor(
    private val exclusivityAreaBlockCalculator: ExclusivityAreaBlockCalculator,
) : Producer {
    @Produces
    fun produces(
        retailerToken: Token<RETAILER>?,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): BlockedBrands {
        if (shouldSkipExclusivityComputation || retailerToken == null) {
            return BlockedBrands.EMPTY
        }

        return exclusivityAreaBlockCalculator.getBlockedBrandsOrRecordUnresolved(retailerToken)
            ?: BlockedBrands.EMPTY
    }
}
