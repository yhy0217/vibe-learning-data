package com.faire.catalogs.product_attribute_coverage

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea.FAIRE_PLUS
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType.BrandToken
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ProductAttributeCoverageMigratingSetting : ObjectSettingsCollectionDefinition(FAIRE_PLUS) {
    val PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202:
        FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
            identifierType = BrandToken,
            docs = """
                Chooses where Product Attribute Coverage requests for the brand are served: the catalogs service
                when true, the monolith when false.

                Read only by the monolith routing client and the catalogs service. Not exposed to any frontend.
            """.trimIndent(),
            defaultValue = false,
            defaultTestValue = false,
            notifyAfter = "2027-03-02",
        )
}
