package com.faire.carts.producers

import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ItemsWithProductDataProducer @Inject constructor() : Producer {
    @Produces
    fun produce(productDataPartition: ProductDataPartition): AutoResolvedCartItemsWithoutProductFields {
        return AutoResolvedCartItemsWithoutProductFields(productDataPartition.itemsWithProductData)
    }
}
