package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object BackendProductLocalizationSettings :
    ObjectSettingsCollectionDefinition(ProductArea.TRANSLATIONS) {
    val ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724: FeatureToggleSetting<Boolean, Token<PRODUCT>> by
        featureToggle(
            identifierType = SettingIdentifierType.ProductToken,
            docs = "Enable the DynamoDB-backed localization read path for monolith product entities",
            defaultValue = false,
            defaultTestValue = true,
            notifyAfter = "2026-10-22",
        )
}
