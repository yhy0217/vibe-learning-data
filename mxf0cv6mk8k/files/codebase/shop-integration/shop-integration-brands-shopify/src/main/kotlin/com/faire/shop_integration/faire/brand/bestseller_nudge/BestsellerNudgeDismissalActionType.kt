package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.shop_integration.ShopifyMissingDraftDismissActionType
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_UNKNOWN

internal object BestsellerNudgeDismissalActionType {
    const val KEEP = "keep"
    const val DELETE = "delete"

    /**
     * Converts a validated (non-UNKNOWN) [ShopifyMissingDraftDismissActionType] to its DB storage value.
     * Callers must reject [SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_UNKNOWN] at the API boundary first.
     */
    fun toStorageValue(actionType: ShopifyMissingDraftDismissActionType): String {
        return when (actionType) {
            SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP -> KEEP
            SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE -> DELETE
            SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_UNKNOWN ->
                error("actionType must be validated as KEEP or DELETE before reaching storage")
        }
    }
}
