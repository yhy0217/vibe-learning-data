package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.flatMapToSet
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.mapToInventoryKeys
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantOptionInventoryProducer @Inject constructor(
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
) : Producer {
    @Produces
    fun produces(candidatesByToken: Map<Token<PRODUCT>, LayoutProduct>): RetailerAssistantAvailableUnits {
        val keys = candidatesByToken.values.flatMapToSet { product ->
            product.options.mapToInventoryKeys(
                productTokenSelector = { product.token },
                optionTokenSelector = { token },
            )
        }
        if (keys.isEmpty()) {
            return RetailerAssistantAvailableUnits(mapOf())
        }
        return RetailerAssistantAvailableUnits(productOptionAvailableInventoryFetcher.getAvailableUnits(keys))
    }
}
