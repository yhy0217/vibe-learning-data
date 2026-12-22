package com.faire.catalogs.product_attribute_coverage

import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageMigratingSetting.PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202
import com.faire.settings.configuration.SettingConfigurationModule

internal object ProductAttributeCoverageMigratingSettingConfigurationModule :
    SettingConfigurationModule(ProductAttributeCoverageMigratingSetting) {
    override fun configureValues() {
        setting(PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202) {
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
