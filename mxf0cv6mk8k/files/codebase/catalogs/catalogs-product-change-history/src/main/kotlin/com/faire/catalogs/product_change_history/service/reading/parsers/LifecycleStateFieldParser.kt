package com.faire.catalogs.product_change_history.service.reading.parsers

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange
import com.faire.testing.OpenForTesting
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import jakarta.inject.Inject
import jakarta.inject.Singleton

@OpenForTesting
@Singleton
internal class LifecycleStateFieldParser @Inject constructor(
    private val gson: Gson,
) : FieldValueParser {
    override fun parseFieldChange(entry: ProductChangeHistoryEntryData): FieldParseResult {
        val oldValue = if (entry.beforeValue != null) {
            parseLifecycleState(entry.beforeValue) ?: return FieldParseResult.Failure(
                "Invalid lifecycle state value: ${entry.beforeValue}",
            )
        } else {
            null
        }

        val newValue = if (entry.afterValue != null) {
            parseLifecycleState(entry.afterValue) ?: return FieldParseResult.Failure(
                "Invalid lifecycle state value: ${entry.afterValue}",
            )
        } else {
            null
        }

        return FieldParseResult.Success(
            ProductFieldChange(
                lifecycleStateChange = ProductFieldChange.LifecycleStateChange(
                    oldValue = oldValue,
                    newValue = newValue,
                ),
            ),
        )
    }

    private fun parseLifecycleState(jsonValue: String): Product.LifecycleState? {
        return try {
            val value = gson.fromJson(jsonValue, String::class.java)
            Product.LifecycleState.valueOf(value)
        } catch (e: JsonSyntaxException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
