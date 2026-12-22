package com.faire.catalogs.product_change_history.service.reading

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFieldChange
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Service for fetching and parsing product change history for a specific version into the API response.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductFieldChangeFilter @Inject constructor() {
    /**
     * Determines whether a given product change history entry should be filtered out.
     */
    fun shouldIncludeEntry(entry: ProductChangeHistoryEntryData): Boolean {
        return !isDefaultOptionLifecycleChange(entry)
    }

    /**
     * Filters out lifecycle state changes for the default product option.
     * The option should always have the same state as the product, so showing this
     * twice creates a confusing user experience.
     */
    private fun isDefaultOptionLifecycleChange(
        entry: ProductChangeHistoryEntryData,
    ): Boolean {
        return entry.fieldType == ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE &&
            entry.productOptionToken != null &&
            entry.productOptionName == null
    }
}
