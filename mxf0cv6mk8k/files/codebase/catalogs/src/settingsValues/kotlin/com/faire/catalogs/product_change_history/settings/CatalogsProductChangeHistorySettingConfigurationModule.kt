package com.faire.catalogs.product_change_history.settings

import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.ENABLED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES_TO_RECORD
import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES
import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.PRODUCT_CHANGE_HISTORY_EXPOSED_TTL_DAYS
import com.faire.proto.data.ProductFieldChange.FieldType.BACKORDERED_UNTIL_DATE
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.settings.configuration.SettingConfigurationModule

private val FIELD_TYPES_TO_RECORD = setOf(
    WHOLESALE_PRICE,
    RETAIL_PRICE,
    LIFECYCLE_STATE,
    OPTION_LIFECYCLE_STATE,
    ON_HAND_INVENTORY,
    BACKORDERED_UNTIL_DATE,
)

internal object CatalogsProductChangeHistorySettingConfigurationModule : SettingConfigurationModule(CatalogsProductChangeHistorySettings) {
    override fun configureValues() {
        setting(EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES) {
            staging {
                singleValue {
                    setOf(
                        WHOLESALE_PRICE,
                        RETAIL_PRICE,
                        LIFECYCLE_STATE,
                        OPTION_LIFECYCLE_STATE,
                        ON_HAND_INVENTORY,
                    )
                }
            }
            production {
                singleValue {
                    setOf(
                        WHOLESALE_PRICE,
                        RETAIL_PRICE,
                        LIFECYCLE_STATE,
                        OPTION_LIFECYCLE_STATE,
                        ON_HAND_INVENTORY,
                    )
                }
            }
        }

        setting(PRODUCT_CHANGE_HISTORY_EXPOSED_TTL_DAYS) {
            staging {
                singleValue { 90 }
            }
            production {
                singleValue { 90 }
            }
        }

        setting(ENABLED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES_TO_RECORD) {
            staging {
                singleValue { FIELD_TYPES_TO_RECORD }
            }
            production {
                singleValue { FIELD_TYPES_TO_RECORD }
            }
        }
    }
}
