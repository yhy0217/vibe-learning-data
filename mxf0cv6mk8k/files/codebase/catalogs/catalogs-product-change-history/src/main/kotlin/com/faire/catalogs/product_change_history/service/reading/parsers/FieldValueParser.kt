package com.faire.catalogs.product_change_history.service.reading.parsers

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData

/**
 * Interface for parsing different types of field values from product change history entries, parsing
 * the json string representation of a field change.
 */
internal interface FieldValueParser {
    fun parseFieldChange(entry: ProductChangeHistoryEntryData): FieldParseResult
}
