package com.faire.catalogs.product_change_history.service.reading.parsers

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.proto.data.ProductFieldChange
import com.faire.testing.OpenForTesting
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

@OpenForTesting
@Singleton
internal class LongFieldParser @Inject constructor(
    private val gson: Gson,
) : FieldValueParser {
    override fun parseFieldChange(entry: ProductChangeHistoryEntryData): FieldParseResult {
        val oldValue = if (entry.beforeValue != null) {
            parseLong(entry.beforeValue) ?: return FieldParseResult.Failure(
                "Failed to parse value ${entry.beforeValue} to Long",
            )
        } else {
            null
        }

        val newValue = if (entry.afterValue != null) {
            parseLong(entry.afterValue) ?: return FieldParseResult.Failure(
                "Failed to parse value ${entry.afterValue} to Long",
            )
        } else {
            null
        }

        return FieldParseResult.Success(
            ProductFieldChange(
                longChange = ProductFieldChange.LongChange(
                    oldValue = oldValue,
                    newValue = newValue,
                ),
            ),
        )
    }

    private fun parseLong(jsonValue: String): Long? {
        return try {
            gson.fromJson(jsonValue, Long::class.java)
        } catch (e: Exception) {
            null
        }
    }
}
