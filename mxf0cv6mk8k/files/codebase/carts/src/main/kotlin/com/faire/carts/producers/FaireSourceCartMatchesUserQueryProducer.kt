package com.faire.carts.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FaireSourceCartMatchesUserQueryProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @FaireSourceCartQuery paginatedBrandCartsData: PaginatedBrandCartsProducer.PaginatedBrandCartsData,
    ): Boolean {
        return paginatedBrandCartsData.brandCarts.isNotEmpty()
    }
}
