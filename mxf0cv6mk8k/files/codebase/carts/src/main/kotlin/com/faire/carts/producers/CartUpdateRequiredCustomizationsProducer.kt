package com.faire.carts.producers

import com.faire.carts.UpdateCartValidator
import com.faire.carts.UpdateRequestCartItem
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data object CartUpdateRequiredCustomizationsVerified

@Singleton
internal class CartUpdateRequiredCustomizationsProducer @Inject internal constructor(
    private val updateCartValidator: UpdateCartValidator,
) : Producer {
    @Produces
    fun produces(
        context: CartUpdateContext,
        cartItemsToModify: List<UpdateRequestCartItem>,
        productData: CartUpdateProductData,
    ): CartUpdateRequiredCustomizationsVerified {
        if (!context.isForBrandInvoice) {
            updateCartValidator.validateRequiredCustomizations(
                products = productData.productTokenToProduct.values,
                cartItems = cartItemsToModify,
                productOptionTokenToProductOptions = productData.productOptionTokenToProductOption,
            )
        }
        return CartUpdateRequiredCustomizationsVerified
    }
}
