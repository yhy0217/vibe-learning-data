package com.faire.carts.producers

import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.restrictions.PreorderRestrictionChecker
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data object CartUpdatePreorderRestrictionsVerified

@Singleton
internal class CartUpdatePreorderRestrictionsProducer @Inject internal constructor(
    private val preorderRestrictionChecker: PreorderRestrictionChecker,
) : Producer {
    @Produces
    fun produces(
        context: CartUpdateContext,
        cartItemsToModify: List<UpdateRequestCartItem>,
        productData: CartUpdateProductData,
    ): CartUpdatePreorderRestrictionsVerified {
        if (!context.isForBrandInvoice && !context.isForPurchaseOrder && !context.bypassPreorderViewFilter) {
            preorderRestrictionChecker.verifyRestrictions(
                cartRetailer = context.cartRetailer,
                cartItems = cartItemsToModify,
                productOptionTokenToProductOption = productData.productOptionTokenToProductOption,
            )
        }
        return CartUpdatePreorderRestrictionsVerified
    }
}
