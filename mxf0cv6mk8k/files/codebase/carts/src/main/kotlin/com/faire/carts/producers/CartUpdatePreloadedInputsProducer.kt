package com.faire.carts.producers

import com.faire.carts.UpdateRequestBrandCart
import com.faire.carts.UpdateRequestCartItem
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
@TagProductArea(ProductArea.CART)
internal class CartUpdatePreloadedInputsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        context: CartUpdateContext,
        cartItemsToModify: List<UpdateRequestCartItem>,
        brandCartsToModify: List<UpdateRequestBrandCart>,
        requestedShipDates: Map<Token<BRAND>, Long>,
        requestedPrepacks: CartUpdateRequestedPrepacks,
        productData: CartUpdateProductData,
        customizationData: CartUpdateCustomizationData,
        prepackData: CartUpdatePrepackData,
        brandTokens: CartUpdateBrandTokens,
        fulfilledByFaireStatuses: BrandFulfilledByFaireStatuses,
        platformRestrictionsVerified: CartUpdatePlatformRestrictionsVerified,
        preorderRestrictionsVerified: CartUpdatePreorderRestrictionsVerified,
        prepackRatiosVerified: CartUpdatePrepackRatiosVerified,
        requiredCustomizationsVerified: CartUpdateRequiredCustomizationsVerified,
    ): CartUpdatePreloadedInputs {
        return CartUpdatePreloadedInputs(
            context = context,
            cartItemsToModify = cartItemsToModify,
            brandCartsToModify = brandCartsToModify,
            requestedShipDates = requestedShipDates,
            requestedPrepacks = requestedPrepacks,
            productData = productData,
            customizationData = customizationData,
            prepackData = prepackData,
            brandTokens = brandTokens,
            fulfilledByFaireStatuses = fulfilledByFaireStatuses,
            platformRestrictionsVerified = platformRestrictionsVerified,
            preorderRestrictionsVerified = preorderRestrictionsVerified,
            prepackRatiosVerified = prepackRatiosVerified,
            requiredCustomizationsVerified = requiredCustomizationsVerified,
        )
    }
}
