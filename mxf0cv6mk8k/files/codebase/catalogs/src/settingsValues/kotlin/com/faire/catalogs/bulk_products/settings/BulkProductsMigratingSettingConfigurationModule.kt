package com.faire.catalogs.bulk_products.settings

import com.faire.catalogs.bulk_products.settings.BulkProductsMigratingSetting.BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304
import com.faire.settings.configuration.SettingConfigurationModule

internal object BulkProductsMigratingSettingConfigurationModule :
    SettingConfigurationModule(BulkProductsMigratingSetting) {
    override fun configureValues() {
        setting(BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    default { directValue { false } }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    default { directValue { false } }
                }
            }
        }
    }
}
