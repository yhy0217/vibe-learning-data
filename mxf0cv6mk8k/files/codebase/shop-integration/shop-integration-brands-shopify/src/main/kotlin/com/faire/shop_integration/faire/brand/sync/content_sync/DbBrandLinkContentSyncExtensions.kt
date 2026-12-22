package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.shop_integration.link.brand.DbBrandLink

internal fun DbBrandLink.toContentSyncSettings(): BrandProductContentSyncService.ContentSyncSettings {
    if (!contentSyncMasterEnabled) {
        return BrandProductContentSyncService.ContentSyncSettings.FULLY_DISABLED
    }
    return BrandProductContentSyncService.ContentSyncSettings(
        pushNames = pushNames,
        pushDescriptions = pushDescriptions,
        pushImages = pushImages,
        pushSku = pushSku,
        pushUpc = pushUpc,
        pushHarmonizedSystemCode = pushHarmonizedSystemCode,
        pushWeight = pushWeight,
        pushCountryOfOrigin = pushCountryOfOrigin,
    )
}

internal fun DbBrandLink.isImageContentSyncEnabled(): Boolean = toContentSyncSettings().pushImages

internal fun DbBrandLink.isTextContentSyncEnabled(): Boolean {
    return toContentSyncSettings().hasAnyTextFieldEnabled()
}
