package com.faire.shop_integration.link.brand

import com.faire.shop_integration.BrandLinkSummary
import com.faire.shop_integration.ContentSyncFieldEnabledTimestamps

internal data class BrandLinkSummaryResult(
    val summary: BrandLinkSummary,
    val contentSyncFieldEnabledTimestamps: ContentSyncFieldEnabledTimestamps?,
)
