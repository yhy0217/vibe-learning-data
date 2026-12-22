package com.faire.carts.producers

import com.faire.carts.UpdateRequestBrandCart
import com.faire.carts.UpdateRequestCartItem
import com.faire.common.Token
import com.faire.common.TokenType.BRAND

internal data class CartUpdatePreloadedInputs(
    val context: CartUpdateContext,
    val cartItemsToModify: List<UpdateRequestCartItem>,
    val brandCartsToModify: List<UpdateRequestBrandCart>,
    val requestedShipDates: Map<Token<BRAND>, Long>,
    val requestedPrepacks: CartUpdateRequestedPrepacks,
    val productData: CartUpdateProductData,
    val customizationData: CartUpdateCustomizationData,
    val prepackData: CartUpdatePrepackData,
    val brandTokens: CartUpdateBrandTokens,
    val fulfilledByFaireStatuses: BrandFulfilledByFaireStatuses,
    val platformRestrictionsVerified: CartUpdatePlatformRestrictionsVerified,
    val preorderRestrictionsVerified: CartUpdatePreorderRestrictionsVerified,
    val prepackRatiosVerified: CartUpdatePrepackRatiosVerified,
    val requiredCustomizationsVerified: CartUpdateRequiredCustomizationsVerified,
) {
    /**
     * Returns the first of [Input]'s entries, in declaration order, that differs from what these inputs were loaded
     * for, or null when the update matches them and they can be reused.
     */
    fun findChangedInput(
        context: CartUpdateContext,
        cartItemsToModify: List<UpdateRequestCartItem>,
        brandCartsToModify: List<UpdateRequestBrandCart>,
        requestedShipDates: Map<Token<BRAND>, Long>,
    ): Input? = when {
        this.context != context -> Input.CONTEXT
        this.cartItemsToModify != cartItemsToModify -> Input.CART_ITEMS
        this.brandCartsToModify != brandCartsToModify -> Input.BRAND_CARTS
        this.requestedShipDates != requestedShipDates -> Input.REQUESTED_SHIP_DATES
        else -> null
    }

    enum class Input {
        CONTEXT,
        CART_ITEMS,
        BRAND_CARTS,
        REQUESTED_SHIP_DATES,
    }
}
