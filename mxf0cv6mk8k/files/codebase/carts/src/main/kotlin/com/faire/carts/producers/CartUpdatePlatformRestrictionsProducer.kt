package com.faire.carts.producers

import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.restrictions.PlatformRestrictionChecker
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data object CartUpdatePlatformRestrictionsVerified

@Singleton
internal class CartUpdatePlatformRestrictionsProducer @Inject internal constructor(
    private val platformRestrictionChecker: PlatformRestrictionChecker,
) : Producer {
    @Produces
    fun produces(
        context: CartUpdateContext,
        cartItemsToModify: List<UpdateRequestCartItem>,
        productData: CartUpdateProductData,
    ): CartUpdatePlatformRestrictionsVerified {
        if (!context.isForBrandInvoice && !context.isForPurchaseOrder) {
            platformRestrictionChecker.verifyRestrictions(
                cartRetailer = context.cartRetailer,
                cartItems = cartItemsToModify,
                productOptionTokenToProductOption = productData.productOptionTokenToProductOption,
            )
        }
        return CartUpdatePlatformRestrictionsVerified
    }
}
