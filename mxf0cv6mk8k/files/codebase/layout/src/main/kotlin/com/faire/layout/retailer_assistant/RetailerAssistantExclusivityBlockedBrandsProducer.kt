package com.faire.layout.retailer_assistant

import com.faire.core.session.SessionData
import com.faire.exclusivity.ExclusivityAreaBlockCalculator
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.layout.exclusivity.getBlockedBrandsOrRecordUnresolved
import com.faire.layout.exclusivity.shouldSkipExclusivityComputations
import com.faire.layout.retailers.retailerToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantExclusivityBlockedBrandsProducer @Inject constructor(
    private val exclusivityAreaBlockCalculator: ExclusivityAreaBlockCalculator,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
        sessionData: SessionData,
        layoutRetailer: LayoutRetailer?,
    ): BlockedBrands? {
        if (request.includeBrands == false || layoutRetailer?.isOnlineOnly == true) {
            return BlockedBrands.EMPTY
        }
        if (settings.shouldSkipExclusivityComputations(sessionData)) {
            return BlockedBrands.EMPTY
        }
        val retailerToken = layoutRetailer?.retailerToken() ?: return null

        return exclusivityAreaBlockCalculator.getBlockedBrandsOrRecordUnresolved(retailerToken)
    }
}
