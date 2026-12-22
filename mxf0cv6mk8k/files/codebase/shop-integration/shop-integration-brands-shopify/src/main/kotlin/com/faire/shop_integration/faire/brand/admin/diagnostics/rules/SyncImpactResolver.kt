package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact

internal object SyncImpactResolver {
    fun bulkExclusion(isReleased: Boolean?): SyncFailureImpact =
        if (isReleased == true) SyncFailureImpact.DRAFT_FALLBACK else SyncFailureImpact.EXCLUDED

    fun productCreationFailure(isReleased: Boolean?): SyncFailureImpact =
        if (isReleased == true) SyncFailureImpact.DRAFT_FALLBACK else SyncFailureImpact.PRODUCT_FAILED
}
