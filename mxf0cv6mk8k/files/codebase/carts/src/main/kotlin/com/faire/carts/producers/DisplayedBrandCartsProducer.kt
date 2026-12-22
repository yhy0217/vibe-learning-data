package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isSelected
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Keeps only the cart items in the `active` bucket of [CartItemPartition] for each brand
 * cart. Brand carts are always preserved (even when empty after filtering) so downstream
 * producers keyed by brand token never encounter missing entries.
 *
 * Unselected items are dropped only when the request sets `includeOnlySelectedItems`, matching
 * the displayed item lists, so that shipment groups list every item the retailer sees.
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class DisplayedBrandCartsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        brandCarts: List<BrandCart>,
        partition: CartItemPartition,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): List<BrandCart> {
        val includeOnlySelected = validatedGetCartRequest.includeOnlySelectedItems
        return brandCarts.map { brandCart ->
            val displayedItems = brandCart.items.filter { item ->
                val token = item.token ?: return@filter false
                token.toToken() in partition.activeTokens && (!includeOnlySelected || item.isSelected())
            }
            brandCart.copy(items = displayedItems)
        }
    }
}
