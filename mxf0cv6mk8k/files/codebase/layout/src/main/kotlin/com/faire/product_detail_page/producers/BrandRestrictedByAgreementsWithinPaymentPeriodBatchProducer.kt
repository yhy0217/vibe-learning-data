package com.faire.product_detail_page.producers

import com.faire.address.FaireEncodedH3Prefix
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.exclusivity.LayoutNeighbourRestrictionCalculator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedByAgreementsWithinPaymentPeriod
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.retailers.RadiusCalculator.Companion.FaireExclusivityZoneData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandRestrictedByAgreementsWithinPaymentPeriodBatchProducer @Inject constructor(
    private val neighbourRestrictionCalculator: LayoutNeighbourRestrictionCalculator,
) : Producer {
    @Produces
    @BrandRestrictedByAgreementsWithinPaymentPeriod
    fun produces(
        brandTokens: List<Token<BRAND>>,
        faireExclusivityZoneData: FaireExclusivityZoneData?,
        neighboursH3IndexPrefixes: Set<FaireEncodedH3Prefix>,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Map<Token<BRAND>, Boolean> {
        if (shouldSkipExclusivityComputation || faireExclusivityZoneData == null) {
            return brandTokens.associateWith { false }
        }

        return neighbourRestrictionCalculator.hasRetailerNeighboursWithAgreementsWithinPaymentPeriodByBrandToken(
            brandTokens = brandTokens.toSet(),
            faireExclusivityZoneData = faireExclusivityZoneData,
            neighboursH3IndexPrefixes = neighboursH3IndexPrefixes,
        )
    }
}
