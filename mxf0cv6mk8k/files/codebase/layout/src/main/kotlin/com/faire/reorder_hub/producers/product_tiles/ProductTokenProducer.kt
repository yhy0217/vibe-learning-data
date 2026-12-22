package com.faire.reorder_hub.producers.product_tiles

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ReorderHubProductSearchResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductTokenProducer @Inject constructor() : Producer {
    @Produces
    fun produces(response: ReorderHubProductSearchResponse): List<Token<PRODUCT>> {
        return response.rpcProducts.mapNotNull { it.token?.toToken() }
    }
}
