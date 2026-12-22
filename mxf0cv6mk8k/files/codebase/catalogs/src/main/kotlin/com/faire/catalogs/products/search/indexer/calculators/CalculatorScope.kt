package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest

/** Types of partial updates that can be made a product */
enum class CalculatorScope {
    CORE_DATA,
    PRODUCT_TAGS,
    INVENTORY_UNITS,
    INVENTORY_SIGNALS,
    LISTING_QUALITY_ISSUES,
    LISTING_QUALITY_RECOMMENDATIONS,
    WEB_BRIDGE,
    BESTSELLER,
    PRODUCT_COLLECTIONS,
    DORMANT_STATUS,
    RELATIVE_POSITION,
    PUBLISH_READINESS,
}

/**
 * Extension function to convert a Set<CalculatorScope> to all relevant UpdateScopes.
 * This function returns all UpdateScopes that are represented by the given calculator scopes,
 * providing more granular scope tracking for metrics.
 *
 * @return Set of all relevant UpdateScopes
 */
fun Set<CalculatorScope>.toUpdateScopes(): Set<IndexUpdateRequest.UpdateScope> {
    // Check if it's a full scope first
    if (IndexUpdateRequest.UpdateScope.isFullScope(this)) {
        return setOf(IndexUpdateRequest.UpdateScope.FULL)
    }

    // Find all matching scopes based on calculator scopes
    val matchingScopes = IndexUpdateRequest.UpdateScope.entries.filter { scope ->
        scope.calculatorScopes.isNotEmpty() &&
            this.containsAll(scope.calculatorScopes.toSet())
    }.toSet()

    // If no matches found, return IS_SEARCHABLE as fallback
    return matchingScopes.ifEmpty { setOf(IndexUpdateRequest.UpdateScope.IS_SEARCHABLE) }
}
