package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.shop_integration.PreorderSyncSettings

internal fun PreorderSyncSettings.toPreorderSyncSettingValues(): PreorderSyncSettingValues {
    return PreorderSyncSettingValues(
        preorderProductSyncMode = PreorderProductSyncMode.valueOf(preorderProductSyncMode!!.name),
        unsupportedPreorderSourceFeedback = unsupportedPreorderSourceFeedback
            ?.trim()
            ?.takeIf { feedback -> feedback.isNotEmpty() },
        missingShipWindowHandling = missingShipWindowHandling
            ?.let { handling -> PreorderMissingShipWindowHandling.valueOf(handling.name) },
        defaultShipWindowStartDaysAfterBecomingPreorder = defaultShipWindowStartDaysAfterBecomingPreorder,
        defaultShipWindowEndDaysAfterStart = defaultShipWindowEndDaysAfterStart,
        orderDeadline = orderDeadline?.let { deadline -> PreorderOrderDeadline.valueOf(deadline.name) },
        orderDeadlineDaysBeforeShipWindow = orderDeadlineDaysBeforeShipWindow,
        sellingPlanMatchHandling = sellingPlanMatchHandling
            ?.let { handling -> SellingPlanMatchHandling.valueOf(handling.name) },
    )
}
