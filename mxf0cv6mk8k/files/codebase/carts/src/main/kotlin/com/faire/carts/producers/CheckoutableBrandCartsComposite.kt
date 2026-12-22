package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.availability.CartItemAvailabilityComposite
import com.faire.carts.availability.CartItemsForAvailabilityCheckProducer
import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.carts.producers.qualifiers.AutoRemovedCartItems
import com.faire.carts.producers.qualifiers.DisplayedBrandCarts
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem

/**
 * Produces brand carts containing only items that are available for checkout — i.e. neither
 * saved-for-later, auto-removed, nor live-OOS.
 */
@Dependency(AutoRemovedCartItemTokenProducer::class, AutoRemovedCartItems::class)
@Dependency(AutoRemovedCartItemsWithoutProductFieldsProducer::class, AutoRemovedCartItems::class)
@Dependency(CartItemAvailabilityComposite::class)
@Dependency(CartItemPartitionProducer::class)
@Dependency(CartItemsForAvailabilityCheckProducer::class)
@Dependency(CheckoutableBrandCartsProducer::class)
@Dependency(DisplayedBrandCartsProducer::class, DisplayedBrandCarts::class)
internal interface CheckoutableBrandCartsComposite : Producer {
    @Produces
    fun produces(
        brandCarts: List<BrandCart>,
        paginatedBrandCartsData: PaginatedBrandCartsProducer.PaginatedBrandCartsData,
        validatedGetCartRequest: ValidatedGetCartRequest,
        autoResolvedCartItemWithoutProductFields: AutoResolvedCartItemsWithoutProductFields,
        cartItems: List<CartItem>,
        cartProductsByProductToken: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductOptionsByProductOptionToken: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    ): List<BrandCart>
}
