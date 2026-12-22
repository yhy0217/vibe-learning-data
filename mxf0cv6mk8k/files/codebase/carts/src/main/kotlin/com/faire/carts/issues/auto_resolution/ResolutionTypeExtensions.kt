package com.faire.carts.issues.auto_resolution

import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateResolutionType

internal fun ResolutionType.toProtoResolutionType(): CartItemUpdateResolutionType {
    return when (this) {
        ResolutionType.PRICE_UPDATED -> CartItemUpdateResolutionType.PRICE_UPDATED
        ResolutionType.QUANTITY_UPDATED -> CartItemUpdateResolutionType.QUANTITY_UPDATED
        ResolutionType.ITEM_REMOVED -> CartItemUpdateResolutionType.ITEM_REMOVED
        ResolutionType.TESTER_REMOVED -> CartItemUpdateResolutionType.TESTER_REMOVED
        // we shouldn't call this on no ops resolutions because we shouldn't expose them to the client
        ResolutionType.NO_OP, ResolutionType.TEST_ONLY -> CartItemUpdateResolutionType.CART_ITEM_UPDATE_RESOLUTION_TYPE_UNKNOWN
    }
}
