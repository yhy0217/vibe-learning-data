package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.ContentSyncToggles
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.SyncSettingsSnapshot
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField

internal object ContentSyncTogglesBuilder {
    fun build(settings: SyncSettingsSnapshot): ContentSyncToggles = ContentSyncToggles(
        masterEnabled = settings.contentSyncMasterEnabled,
        perFieldControlsEnabled = settings.contentFieldControlsSettingOn,
        fields = ContentSyncField.entries.map { field ->
            ContentSyncToggles.FieldToggle(field_ = field.name, enabled = settings.contentFieldToggles.isEnabled(field))
        },
    )
}
