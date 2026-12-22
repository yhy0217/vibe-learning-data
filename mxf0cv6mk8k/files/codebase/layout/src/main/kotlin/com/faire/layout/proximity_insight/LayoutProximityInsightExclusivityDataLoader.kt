package com.faire.layout.proximity_insight

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.layout.persistence.ExclusivityAgreementRequestQueries
import com.faire.persistence.Transactor
import com.faire.proximity_insight.ProximityInsightExclusivityDataLoader
import com.faire.retailers.RadiusCalculator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutProximityInsightExclusivityDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val radiusCalculator: RadiusCalculator,
) : ProximityInsightExclusivityDataLoader {
    override fun getRestrictedBrandTokens(retailerToken: Token<RETAILER>): Set<Token<BRAND>>? {
        return radiusCalculator.getRestrictedBrandsForRetailer(retailerToken)
    }

    override fun isExclusivitySlotTaken(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): Boolean {
        val brandTokens = setOf(brandToken)

        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsBrandTokensForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
            ).isNotEmpty() ||
                ExclusivityAgreementQueries.findUnsettledExclusivityAgreementBrandTokens(
                    session = session,
                    retailerToken = retailerToken,
                    brandTokens = brandTokens,
                    now = clock.currentDateTime(),
                ).isNotEmpty() ||
                ExclusivityAgreementRequestQueries.findPendingRequestBrandTokensForRetailer(
                    session = session,
                    retailerToken = retailerToken,
                    brandTokens = brandTokens,
                ).isNotEmpty()
        }
    }
}
