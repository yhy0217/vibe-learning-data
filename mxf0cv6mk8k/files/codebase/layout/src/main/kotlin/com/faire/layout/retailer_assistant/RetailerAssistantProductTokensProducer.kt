package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class RetailerAssistantProductTokensProducer @Inject constructor() : Producer {
    @Produces
    fun produces(request: BatchFetchRetailerAssistantProductsAndBrandsRequest): Set<Token<PRODUCT>> {
        return request.productTokens.mapToSet { it.toToken<PRODUCT>() }
    }
}
