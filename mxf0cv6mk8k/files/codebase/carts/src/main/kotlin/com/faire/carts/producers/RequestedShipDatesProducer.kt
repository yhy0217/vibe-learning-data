package com.faire.carts.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RequestedShipDatesProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(paginatedBrandCartsData: PaginatedBrandCartsProducer.PaginatedBrandCartsData): Map<String, Long> {
        return paginatedBrandCartsData.brandCarts.mapNotNull { brandCartWithoutItemsField ->
            val brandToken = brandCartWithoutItemsField.brandCart?.brandToken ?: return@mapNotNull null
            val requestedShipDate = brandCartWithoutItemsField.brandCart?.requestedShipDate ?: return@mapNotNull null

            brandToken to requestedShipDate
        }.toMap()
    }
}
