package com.faire.shop_integration.link.brand.preorder_sync

internal data class PreorderSyncSettingValues(
    val preorderProductSyncMode: PreorderProductSyncMode,
    val unsupportedPreorderSourceFeedback: String?,
    val missingShipWindowHandling: PreorderMissingShipWindowHandling?,
    val defaultShipWindowStartDaysAfterBecomingPreorder: Int?,
    val defaultShipWindowEndDaysAfterStart: Int?,
    val orderDeadline: PreorderOrderDeadline?,
    val orderDeadlineDaysBeforeShipWindow: Int?,
    val sellingPlanMatchHandling: SellingPlanMatchHandling?,
)
