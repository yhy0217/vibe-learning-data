package com.faire.layout.retailer_assistant

import com.faire.api.ApiException
import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.retailer_assistant.RetailerAssistantProductsAndBrandsFailureMetric.Labels.FAILING_NODE
import com.faire.layout.retailer_assistant.RetailerAssistantProductsAndBrandsFailureMetric.Labels.REASON
import com.faire.layout.retailer_assistant.RetailerAssistantProductsAndBrandsFailureMetric.Reason
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantProductsAndBrandsService @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    private val productsAndBrandsGraph: RetailerAssistantProductsAndBrandsProducerGraph,
) {
    fun batchFetch(
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
        retailerToken: Token<RETAILER>,
    ): BatchFetchRetailerAssistantProductsAndBrandsResponse {
        requireRequest(request.includeBrands != false || request.brandTokens.isEmpty()) {
            "brandTokens must be empty when includeBrands is false"
        }
        if (request.productTokens.isEmpty() && request.brandTokens.isEmpty()) {
            return BatchFetchRetailerAssistantProductsAndBrandsResponse()
        }
        if (currentSessionInfoProvider.getIfInScope() !is RetailerSessionInfo) {
            RetailerAssistantProductsAndBrandsFailureMetric.increment(
                FAILING_NODE withValue RetailerAssistantFailingNodeResolver.RETAILER_NOT_FOUND_NODE,
                REASON withValue Reason.RETAILER_NOT_FOUND,
            )
            throw ApiException.notFound("Retailer $retailerToken not found")
        }

        return try {
            productsAndBrandsGraph.produce(request)
        } catch (e: Exception) {
            RetailerAssistantProductsAndBrandsFailureMetric.increment(
                FAILING_NODE withValue RetailerAssistantFailingNodeResolver.resolveFailingNode(e),
                REASON withValue RetailerAssistantFailingNodeResolver.resolveReason(e),
            )
            throw e
        }
    }
}
