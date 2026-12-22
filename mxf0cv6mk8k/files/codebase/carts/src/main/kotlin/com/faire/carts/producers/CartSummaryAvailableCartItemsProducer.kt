package com.faire.carts.producers

import com.faire.carts.availability.AvailabilityFilter
import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.availability.CartItemForAvailabilityCheck
import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.carts.producers.qualifiers.IsCartForBrandInvoice
import com.faire.carts.producers.qualifiers.IsCartForPurchaseOrder
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIncludeOnlySelectedItems
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isSelected
import com.faire.core.protos.productOptionToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartSummaryAvailableCartItemsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
        cartItemsForAvailabilityCheck: List<CartItemForAvailabilityCheck>,
        unavailableCartItemReasons: Map<Token<CART_ITEM>, UnavailableReason>,
        @IsCartForBrandInvoice isCartForBrandInvoice: Boolean,
        @IsCartForPurchaseOrder isCartForPurchaseOrder: Boolean,
        @CartSummaryIncludeOnlySelectedItems includeOnlySelectedItems: Boolean,
    ): AutoResolvedCartItemsWithoutProductFields {
        val activeCartItems = cartItemsWithoutProductFields.filter(CartSummaryActiveCartItems::isActiveCartSummaryItem)
        val availabilityFilter = if (isCartForBrandInvoice || isCartForPurchaseOrder) {
            AvailabilityFilter.NONE
        } else {
            AvailabilityFilter.unavailable(cartItemsForAvailabilityCheck, unavailableCartItemReasons)
        }

        return AutoResolvedCartItemsWithoutProductFields(
            activeCartItems
                .filterNot { cartItem ->
                    availabilityFilter.excludes(
                        productOptionToken = cartItem.productOptionToken,
                        prepackToken = cartItem.cartItem!!.productCollectionToken?.toToken(),
                    )
                }
                .filter { !includeOnlySelectedItems || it.cartItem!!.isSelected() },
        )
    }
}
