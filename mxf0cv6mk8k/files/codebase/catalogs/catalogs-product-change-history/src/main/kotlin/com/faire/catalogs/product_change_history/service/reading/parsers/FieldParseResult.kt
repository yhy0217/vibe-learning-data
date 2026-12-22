package com.faire.catalogs.product_change_history.service.reading.parsers

import com.faire.proto.data.ProductFieldChange

/**
 * Represents the result of parsing a field value from a product change history entry.
 */
internal sealed interface FieldParseResult {
    data class Success(val fieldChange: ProductFieldChange) : FieldParseResult
    data class Failure(val reason: String) : FieldParseResult
}
