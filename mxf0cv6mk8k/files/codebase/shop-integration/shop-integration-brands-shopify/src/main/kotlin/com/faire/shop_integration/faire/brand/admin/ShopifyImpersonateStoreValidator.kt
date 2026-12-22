package com.faire.shop_integration.faire.brand.admin

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.conflict
import com.faire.shop_integration.ShopifyImpersonateStore

private const val POS_LINK_ID_FIELD = "posLinkId"

internal object ShopifyImpersonateStoreValidator {
    /**
     * Returns the pos link the session is pinned to. A store without a pos link id cannot be named in a token, so it
     * is not impersonable and is excluded before the brand is judged to have one store or several.
     */
    fun selectPosLinkId(
        activeStores: List<ShopifyImpersonateStore>,
        requestedPosLinkId: String?,
    ): String {
        val selectablePosLinkIds = activeStores.mapNotNull { it.posLinkId?.takeIf { id -> id.isNotBlank() } }
        if (selectablePosLinkIds.isEmpty()) {
            throw conflict("Brand has no active Shopify store to impersonate")
        }
        if (requestedPosLinkId.isNullOrBlank()) {
            return selectablePosLinkIds.singleOrNull() ?: throw badRequest(
                message = "posLinkId is required when the brand has more than one active Shopify store",
                fieldName = POS_LINK_ID_FIELD,
            )
        }
        return selectablePosLinkIds.firstOrNull { it == requestedPosLinkId } ?: throw badRequest(
            message = "posLinkId is not an active Shopify store for this brand",
            fieldName = POS_LINK_ID_FIELD,
        )
    }
}
