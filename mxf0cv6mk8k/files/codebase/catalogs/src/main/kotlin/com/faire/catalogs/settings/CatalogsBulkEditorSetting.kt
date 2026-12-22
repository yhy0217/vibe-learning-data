package com.faire.catalogs.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea.PRODUCT_LISTING_QUALITY
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object CatalogsBulkEditorSetting : ObjectSettingsCollectionDefinition(PRODUCT_LISTING_QUALITY) {
    val ENABLE_BULK_EDITOR_UPDATE_WITH_FILTER_260618: ExperimentSetting<Boolean, Token<BRAND>> by experiment(
        identifierType = BrandToken,
        docs = """
            When treatment, Brand Portal Bulk Editor uses scroll-driven viewport fetch, server-side sort/filter,
            async POST /bulk-edit with filter selection, and EditStore. Control keeps eager fetch, client-side
            sort/filter, and POST /batch-update with explicit product tokens. Keyed on brand_token so all users
            on a brand see the same mode (see bulk-editor fetch/update EDD).
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-06-18",
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )
}
