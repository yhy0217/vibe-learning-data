package com.faire.carts.v2

import com.faire.proto.carts.UpdateCartRequestV2.BrandCartForUpdate
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate

internal object CartUpdateRequestItemsMerger {
    fun merge(
        cartItemsForUpdate: List<CartItemForUpdate>,
        brandCartsForUpdate: List<BrandCartForUpdate>,
    ): List<CartItemForUpdate> {
        return cartItemsForUpdate + brandCartsForUpdate.flatMap { brandCart ->
            brandCart.items.map { item ->
                item.copy(brandToken = item.brandToken ?: brandCart.brandToken)
            }
        }
    }
}
