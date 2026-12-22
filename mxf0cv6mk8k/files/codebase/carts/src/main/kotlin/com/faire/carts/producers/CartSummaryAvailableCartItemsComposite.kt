package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.availability.CartItemAvailabilityComposite
import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.carts.producers.qualifiers.IsCartForBrandInvoice
import com.faire.carts.producers.qualifiers.IsCartForPurchaseOrder
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIncludeOnlySelectedItems
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields

@Dependency(CartItemAvailabilityComposite::class)
@Dependency(CartSummaryAvailableCartItemsProducer::class)
@Dependency(CartSummaryCartItemsForAvailabilityCheckProducer::class)
@Dependency(IsCartForBrandInvoiceProducer::class, IsCartForBrandInvoice::class)
@Dependency(IsCartForPurchaseOrderProducer::class, IsCartForPurchaseOrder::class)
internal interface CartSummaryAvailableCartItemsComposite : Producer {
    @Produces
    fun produces(
        cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
        validatedGetCartRequest: ValidatedGetCartRequest,
        cartProductsByProductToken: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductOptionsByProductOptionToken: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        @CartSummaryIncludeOnlySelectedItems includeOnlySelectedItems: Boolean,
    ): AutoResolvedCartItemsWithoutProductFields
}
