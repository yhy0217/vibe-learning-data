package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.client.CartItemUpdateIdentity
import com.faire.carts.client.TokenOnlyCartItemUpdate
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate

/**
 * Rejects the one update shape the carts service cannot act on unambiguously, for every action that accepts cart
 * item updates. Both entry points into [com.faire.carts.v2.CartsUpdateCartRequestProcessor] check here so a line
 * rejected by one is rejected by the other.
 */
internal object TokenOnlyCartItemUpdateValidator {
    fun validate(cartItemsForUpdate: List<CartItemForUpdate>) {
        for (cartItemForUpdate in cartItemsForUpdate) {
            if (TokenOnlyCartItemUpdate.isAmbiguous(
                    token = cartItemForUpdate.token,
                    identity = cartItemForUpdate.updateIdentity(),
                    hasCustomizations = cartItemForUpdate.customizations.isNotEmpty(),
                )
            ) {
                throw badRequest("Token-only cart item updates cannot include customizations")
            }
        }
    }
}

internal fun CartItemForUpdate.updateIdentity(): CartItemUpdateIdentity {
    return CartItemUpdateIdentity(
        productToken = productToken,
        productOptionToken = productOptionToken,
        productCollectionToken = productCollectionToken,
        brandToken = brandToken,
    )
}
