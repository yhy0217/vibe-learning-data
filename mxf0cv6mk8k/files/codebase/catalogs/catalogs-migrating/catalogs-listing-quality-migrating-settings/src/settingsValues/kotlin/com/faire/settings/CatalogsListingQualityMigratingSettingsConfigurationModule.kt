package com.faire.settings

import com.faire.common.toToken
import com.faire.settings.CatalogsListingQualityMigratingSettings.TAXONOMY_TYPES_TO_EXCLUDE_FOR_DESCRIPTION_RECOMMENDATIONS
import com.faire.settings.configuration.SettingConfigurationModule

internal object CatalogsListingQualityMigratingSettingsConfigurationModule :
    SettingConfigurationModule(CatalogsListingQualityMigratingSettings) {
    override fun configureValues() {
        setting(TAXONOMY_TYPES_TO_EXCLUDE_FOR_DESCRIPTION_RECOMMENDATIONS) {
            staging {
                singleValue {
                    setOf(
                        "tt_92h0y39e0c".toToken(), // Book - Kids
                        "tt_bryjbj8mx2".toToken(), // Book - Adult
                    )
                }
            }
            production {
                singleValue {
                    setOf(
                        "tt_1shqginpiw".toToken(), // Book - Kids
                        "tt_65wyiikk67".toToken(), // Book - Adult
                    )
                }
            }
        }
    }
}
