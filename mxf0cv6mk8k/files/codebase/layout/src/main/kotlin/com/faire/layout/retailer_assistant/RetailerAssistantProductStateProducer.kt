package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.retailer_assistant.RetailerAssistantProductStateLoader.ProductState
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantProductStateProducer @Inject constructor(
    private val productStateLoader: RetailerAssistantProductStateLoader,
) : Producer {
    @Produces
    fun produces(candidatesByToken: Map<Token<PRODUCT>, LayoutProduct>): ProductState {
        return productStateLoader.load(candidatesByToken.values)
    }
}
