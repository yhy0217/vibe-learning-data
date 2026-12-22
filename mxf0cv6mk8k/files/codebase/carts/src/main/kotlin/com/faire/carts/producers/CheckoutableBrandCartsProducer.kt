package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.qualifiers.DisplayedBrandCarts
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isSelected
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Narrows the [DisplayedBrandCarts] to the items that count toward checkout. When the request sets
 * `includeOnlySelectedItemsInTotals`, unselected items are dropped here, which is what keeps every
 * cart money total consistent: brand stats, duties and taxes all read these filtered items, while
 * the displayed item lists and shipment groups are left untouched.
 *
 * Consumers should depend on [CheckoutableBrandCartsComposite] rather than this producer
 * directly so the partition is always wired into the producer graph.
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class CheckoutableBrandCartsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @DisplayedBrandCarts brandCarts: List<BrandCart>,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): List<BrandCart> {
        if (!validatedGetCartRequest.includeOnlySelectedItemsInTotals) {
            return brandCarts
        }
        return brandCarts.map { brandCart ->
            brandCart.copy(items = brandCart.items.filter { it.isSelected() })
        }
    }
}
