package com.faire.layout.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.cache.CaffeineProvider
import com.faire.layout.persistence.LayoutMilestoneData
import com.faire.layout.persistence.RetailerMilestoneQueries
import com.faire.layout.retailers.RetailerMilestoneDataLoader.RetailerMilestoneData
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRetailerMilestoneDataLoader @Inject constructor(
    transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : CachedRetailerMilestoneDataLoader(transactor, caffeineProvider) {
    override fun getLayoutMilestonesForRetailers(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, Set<RetailerMilestoneData>> {
        val results = mutableMapOf<Token<RETAILER>, Set<RetailerMilestoneData>>()
        transactor.runOnChunkedListReadOnly(retailerTokens) { session, retailerToken ->
            val milestones = RetailerMilestoneQueries.getRetailerMilestones(session, retailerToken, eligibleMilestones)
            results[retailerToken] = milestones.toRetailerMilestoneData()
        }

        return results
    }
}

private fun Collection<LayoutMilestoneData>.toRetailerMilestoneData(): Set<RetailerMilestoneData> {
    return this.asSequence()
        .mapToSet { milestone ->
            RetailerMilestoneData(
                retailerMilestone = milestone.retailerMilestone,
                createdAt = milestone.createdAt,
                countUpdatedAt = milestone.countUpdatedAt,
                count = milestone.count,
            )
        }
}
