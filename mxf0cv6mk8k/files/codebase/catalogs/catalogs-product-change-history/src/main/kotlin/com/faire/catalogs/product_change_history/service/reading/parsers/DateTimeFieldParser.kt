package com.faire.catalogs.product_change_history.service.reading.parsers

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.proto.data.ProductFieldChange
import com.faire.testing.OpenForTesting
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@OpenForTesting
@Singleton
internal class DateTimeFieldParser @Inject constructor(
    private val gson: Gson,
) : FieldValueParser {
    override fun parseFieldChange(entry: ProductChangeHistoryEntryData): FieldParseResult {
        val oldValue = if (entry.beforeValue != null) {
            parseEpochMillis(entry.beforeValue) ?: return FieldParseResult.Failure(
                "Failed to parse value ${entry.beforeValue} to DateTime",
            )
        } else {
            null
        }

        val newValue = if (entry.afterValue != null) {
            parseEpochMillis(entry.afterValue) ?: return FieldParseResult.Failure(
                "Failed to parse value ${entry.afterValue} to DateTime",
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

    private fun parseEpochMillis(jsonValue: String): Long? {
        return try {
            gson.fromJson(jsonValue, DateTime::class.java)?.millis
        } catch (e: Exception) {
            null
        }
    }
}
