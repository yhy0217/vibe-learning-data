package com.faire.catalogs.product_change_history.service.reading

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldParseResult
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldValueParser
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.FieldType
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_CHANGE_HISTORY)

/**
 * Builds ProductFieldChange protos from product change history entry data.
 *
 * Takes product change history entry data, parses field values,
 * and assembles complete ProductFieldChange protos with metadata.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@OpenForTesting
internal class ProductFieldChangeBuilder @Inject constructor(
    private val fieldChangeParsers: Map<FieldType, @JvmSuppressWildcards FieldValueParser>,
) {
    fun buildFieldChange(entry: ProductChangeHistoryEntryData): ProductFieldChange? {
        val baseFieldChange = parseFieldChange(entry) ?: return null

        val productOptionDetails = entry.productOptionToken?.let { token ->
            ProductFieldChange.ProductOptionDetails(
                optionToken = token.id,
                displayName = entry.productOptionName,
            )
        }

        return baseFieldChange.copy(
            operation = entry.changeOperation,
            fieldType = entry.fieldType,
            optionDetails = productOptionDetails,
            inventoryLocation = entry.inventoryLocation?.let {
                ProductFieldChange.InventoryLocationDetails(managedBy = it.managedBy)
            },
        )
    }

    private fun parseFieldChange(entry: ProductChangeHistoryEntryData): ProductFieldChange? {
        val fieldType = entry.fieldType
        val parser = fieldChangeParsers[fieldType]
        if (parser == null) {
            logger.error(
                message = "Unsupported field type for entry with fieldName: ${entry.fieldName}",
            )
            return null
        }

        return when (val parseResult = parser.parseFieldChange(entry)) {
            is FieldParseResult.Success -> parseResult.fieldChange
            is FieldParseResult.Failure -> {
                logger.error(
                    message = "Failed to parse field change: ${parseResult.reason}",
                    metadata = mapOf(
                        "fieldName" to entry.fieldName,
                        "fieldType" to fieldType,
                        "entityIdentifier" to entry.entityIdentifier,
                    ),
                )
                null
            }
        }
    }
}
