package com.faire.catalogs.product_change_history.service.reading.parsers

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.proto.data.InventoryQuantity
import com.faire.proto.data.ProductFieldChange
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InventoryQuantityFieldParser @Inject constructor(
    private val gson: Gson,
) : FieldValueParser {
    override fun parseFieldChange(entry: ProductChangeHistoryEntryData): FieldParseResult {
        val oldValue = if (entry.beforeValue != null) {
            parseInventoryQuantity(entry.beforeValue) ?: return FieldParseResult.Failure(
                "Failed to parse value ${entry.beforeValue} to InventoryQuantity",
            )
        } else {
            null
        }

        val newValue = if (entry.afterValue != null) {
            parseInventoryQuantity(entry.afterValue) ?: return FieldParseResult.Failure(
                "Failed to parse value ${entry.afterValue} to InventoryQuantity",
            )
        } else {
            null
        }

        return FieldParseResult.Success(
            ProductFieldChange(
                inventoryQuantityChange = ProductFieldChange.InventoryQuantityChange(
                    oldValue = oldValue,
                    newValue = newValue,
                ),
            ),
        )
    }

    private fun parseInventoryQuantity(jsonValue: String): InventoryQuantity? {
        return try {
            gson.fromJson(jsonValue, InventoryQuantity::class.java)
        } catch (e: Exception) {
            null
        }
    }
}
