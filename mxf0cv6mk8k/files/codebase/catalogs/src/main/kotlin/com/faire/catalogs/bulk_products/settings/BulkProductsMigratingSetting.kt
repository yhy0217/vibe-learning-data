package com.faire.catalogs.bulk_products.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea.BULK_PRODUCT_UPLOAD
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object BulkProductsMigratingSetting : ObjectSettingsCollectionDefinition(BULK_PRODUCT_UPLOAD) {
    val BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = """
            Chooses the source of truth for the brand's bulk product import/export: the catalogs service when true,
            the monolith when false.

            The brand web frontend reads it to pick which service's bulk product routes to call.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = false,
        notifyAfter = "2027-01-01",
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )
}
