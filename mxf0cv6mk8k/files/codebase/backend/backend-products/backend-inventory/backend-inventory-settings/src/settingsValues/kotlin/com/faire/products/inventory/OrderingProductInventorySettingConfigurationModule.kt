package com.faire.products.inventory

import com.faire.settings.configuration.SettingConfigurationModule
import com.faire.settings.types.DurationValue

internal object OrderingProductInventorySettingConfigurationModule :
    SettingConfigurationModule(OrderingProductInventorySetting) {
    override fun configureValues() {
        setting(OrderingProductInventorySetting.REDIS_INVENTORY_CACHE_TTL) {
            productionAndStaging { singleValue { DurationValue.ofHours(30) } }
        }

        setting(OrderingProductInventorySetting.COMMITTED_INVENTORY_SYNC_PRODUCT_PAGE_SIZE) {
            staging { singleValue { 500 } }
            production { singleValue { 10 } }
        }

        setting(OrderingProductInventorySetting.USE_BRAND_ORDER_EVENT_COMMITTED_INVENTORY_FIELD_261022) {
            staging {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { true } }
                }
            }
            production {
                segments {
                    testSegment("override-enabled") { directValue { true } }
                    testSegment("override-disabled") { directValue { false } }
                    default { directValue { true } }
                }
            }
        }
    }
}
