package com.faire.catalogs.product_change_history.service.recording

import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.ENABLED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES_TO_RECORD
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFieldChange
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Checks whether product change history recording is enabled for a given product.
 */
internal interface ProductChangeHistorySettingsChecker {
    fun isRecordingEnabledForFieldType(
        productToken: Token<PRODUCT>,
        fieldType: ProductFieldChange.FieldType,
    ): Boolean
}

@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class RealProductChangeHistorySettingsChecker @Inject constructor(
    private val settings: Settings,
) : ProductChangeHistorySettingsChecker {

    override fun isRecordingEnabledForFieldType(
        productToken: Token<PRODUCT>,
        fieldType: ProductFieldChange.FieldType,
    ): Boolean {
        val enabledFieldTypes = settings.get(productToken, ENABLED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES_TO_RECORD)

        return fieldType in enabledFieldTypes
    }
}
