package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.retailer_assistant.RetailerAssistantProductTextLoader.ProductText
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantProductTextProducer @Inject constructor(
    private val productTextLoader: RetailerAssistantProductTextLoader,
) : Producer {
    @Produces
    fun produces(
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
        localeKey: LocaleKey,
        candidatesByToken: Map<Token<PRODUCT>, LayoutProduct>,
    ): ProductText {
        return productTextLoader.load(
            productsByToken = candidatesByToken,
            localeKey = localeKey,
            loadsVariationText = request.maxOptionsPerProductOrDefault > 0,
        )
    }
}
