package com.faire.carts.producers

import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.common.filterIf
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandCartsProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        paginatedBrandCartsData: PaginatedBrandCartsData,
        cartItems: List<CartItem>,
        @ShouldIncludeEmptyBrandCarts includeEmptyBrandCarts: Boolean,
    ): List<BrandCart> {
        val cartItemsByBrand = cartItems.groupBy { it.brandToken }
        return paginatedBrandCartsData.brandCarts
            .map { it.brandCart!!.newBuilder().items(cartItemsByBrand.getOrElse(it.brandCart!!.brandToken) { listOf() }).build() }
            .filterIf(!includeEmptyBrandCarts) { it.items.isNotEmpty() } // only consider brand carts with items
            .toList()
    }

    annotation class ShouldIncludeEmptyBrandCarts
}
