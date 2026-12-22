package com.faire.catalogs.products.settings

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object Product3dModelsSettings : ObjectSettingsCollectionDefinition(ProductArea.PRODUCT_PAGE) {
    val ENABLE_PRODUCT_3D_MODELS_260914: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = BrandToken,
        docs = "Enables Catalogs 3D product models for a brand. Off until a follow-up rollout.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-03-14",
    )

    val PRODUCT_OPTION_3D_MODEL_GENERATION_TIMEOUT_MS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Maximum time in milliseconds to poll Tripo for a product-option 3D generation before marking ERROR.",
        defaultValue = 180_000L,
    )

    val MAX_PRODUCT_3D_MODEL_GLB_BYTES: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = "Maximum size, in bytes, of a product option 3D model GLB that Catalogs will accept or publish.",
        defaultValue = 100 * 1024 * 1024,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )
}
