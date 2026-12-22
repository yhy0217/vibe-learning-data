package com.faire.settings

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object CatalogsListingQualityMigratingSettings : ObjectSettingsCollectionDefinition(ProductArea.PRODUCT_LISTING_QUALITY) {
    val TAXONOMY_TYPES_TO_EXCLUDE_FOR_DESCRIPTION_RECOMMENDATIONS:
        ConfigurationSetting<Set<Token<TAXONOMY_TYPE>>, Unit> by configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            docs = "Taxonomy types to exclude for description recommendations.",
            defaultValue = setOf(),
        )
}
