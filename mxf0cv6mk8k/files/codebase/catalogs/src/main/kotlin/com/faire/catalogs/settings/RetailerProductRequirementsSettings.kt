package com.faire.catalogs.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object RetailerProductRequirementsSettings : ObjectSettingsCollectionDefinition(ProductArea.UPMARKET_PLUS) {
    val REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS: ConfigurationSetting<Set<String>, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
            Allowlist of taxonomy attribute slugs that Upmarket+ retailers can set product
            requirements on. GetRequirableProductAttributesAction only returns attributes on
            this list, so the requirements settings page can only offer curated attributes
            (e.g. allergens, diet, care instructions). Empty means no taxonomy attributes are
            requirable; fixed product fields (GTIN, weight, ...) are unaffected.
        """.trimIndent(),
        defaultValue = setOf(),
        defaultTestValue = setOf(),
    )
}
