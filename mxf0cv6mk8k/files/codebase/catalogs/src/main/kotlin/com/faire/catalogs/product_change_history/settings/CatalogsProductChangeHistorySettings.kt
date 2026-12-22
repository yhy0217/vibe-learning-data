package com.faire.catalogs.product_change_history.settings

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.FieldType.BACKORDERED_UNTIL_DATE
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object CatalogsProductChangeHistorySettings : ObjectSettingsCollectionDefinition(ProductArea.PRODUCT_CHANGE_HISTORY) {
    val EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES: ConfigurationSetting<Set<ProductFieldChange.FieldType>, Unit>
        by configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            docs = """
                Controls which product field change types are exposed in the product change history API.
                This allows filtering out certain change types from the UI while still recording them.
            """.trimIndent(),
            defaultValue = setOf(
                WHOLESALE_PRICE,
                RETAIL_PRICE,
                LIFECYCLE_STATE,
                ON_HAND_INVENTORY,
                OPTION_LIFECYCLE_STATE,
            ),
            defaultTestValue = setOf(
                WHOLESALE_PRICE,
                RETAIL_PRICE,
                LIFECYCLE_STATE,
                ON_HAND_INVENTORY,
                OPTION_LIFECYCLE_STATE,
            ),
            exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
        )

    val ENABLED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES_TO_RECORD:
        ConfigurationSetting<Set<ProductFieldChange.FieldType>, Token<TokenType.PRODUCT>>
        by configuration(
            identifierType = SettingIdentifierType.ProductToken,
            docs = """
                Controls which product field change types will be recorded in the product change history entries table.
            """.trimIndent(),
            defaultValue = setOf(
                WHOLESALE_PRICE,
                RETAIL_PRICE,
                LIFECYCLE_STATE,
                ON_HAND_INVENTORY,
                OPTION_LIFECYCLE_STATE,
                BACKORDERED_UNTIL_DATE,
            ),
            defaultTestValue = setOf(
                WHOLESALE_PRICE,
                RETAIL_PRICE,
                LIFECYCLE_STATE,
                ON_HAND_INVENTORY,
                OPTION_LIFECYCLE_STATE,
                BACKORDERED_UNTIL_DATE,
            ),
        )

    val PRODUCT_CHANGE_HISTORY_EXPOSED_TTL_DAYS: ConfigurationSetting<Int, Unit>
        by configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            docs = """
                Controls how far back (in days) product change history versions are exposed via the summary API.
                Versions older than this many days are filtered out of query results.
                This is a shared setting used by both backend (for filtering) and frontend (for display).
            """.trimIndent(),
            defaultValue = 90,
            defaultTestValue = 90,
            exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
        )
}
