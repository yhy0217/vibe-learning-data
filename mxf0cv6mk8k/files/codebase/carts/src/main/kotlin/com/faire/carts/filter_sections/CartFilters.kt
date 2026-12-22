package com.faire.carts.filter_sections

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.mapToSet
import com.faire.common.splitPair
import com.faire.search.filters.FilterException

/**
 * Utility constants and functions for cart filters.
 */
object CartFilters {
    const val USER_KEY_PREFIX = "user"
    const val SUBMITTED_FOR_REVIEW_KEY_PREFIX = "submitted_for_review"
    const val SAVED_FOR_LATER_KEY_PREFIX = "saved_for_later"
    const val MINIMUM_REACHED_PREFIX = "minimum_reached"
    const val SALE_PREFIX = "sale"

    const val FILTER_KEY_SEPARATOR = ":"

    const val SUBMITTED_FOR_REVIEW_ALL_CARTS_VALUE = "all_carts"
    const val SUBMITTED_FOR_REVIEW_VALUE = "submitted_for_review"
    const val SAVED_FOR_LATER_VALUE = "saved_for_later"
    const val MINIMUM_REACHED_VALUE = "minimum_reached"
    const val ON_SALE_VALUE = "on_sale"

    val CART_FILTER_IMPROVEMENTS_KEY_PREFIXES = setOf(
        MINIMUM_REACHED_PREFIX,
        SALE_PREFIX,
    )

    private val VALID_KEY_PREFIXES = setOf(
        SUBMITTED_FOR_REVIEW_KEY_PREFIX,
        SAVED_FOR_LATER_KEY_PREFIX,
        MINIMUM_REACHED_PREFIX,
        SALE_PREFIX,
        USER_KEY_PREFIX,
    )

    fun validateFilterKeyPrefixesAndStructure(filterKeys: Set<String>) {
        val invalidKeys = filterKeys.filter { key ->
            val keyParts = key.split(FILTER_KEY_SEPARATOR)
            keyParts.size != 2 || keyParts.firstOrNull() !in VALID_KEY_PREFIXES
        }
        if (invalidKeys.isNotEmpty()) {
            throw badRequest("filter keys contain invalid key(s): $invalidKeys")
        }
    }

    fun buildOptionKey(filterKeyPrefix: String, filterKey: String): String {
        return "${filterKeyPrefix}$FILTER_KEY_SEPARATOR$filterKey"
    }

    /**
     * To be used by SINGLE/TOGGLE filter sections when at most one filter key can be provided by clients.
     */
    fun getFilterValue(filterKeyPrefix: String, filterKeys: Set<String>): String? {
        val filterValues = getFilterValues(filterKeyPrefix, filterKeys)
        if (filterValues.size > 1) throw FilterException.tooManyKeys(filterKeyPrefix)

        return filterValues.singleOrNull()
    }

    fun getFilterValues(filterKeyPrefix: String, filterKeys: Set<String>): Set<String> {
        return filterKeys.asSequence()
            .filter { it.startsWith(filterKeyPrefix) }
            .mapToSet { it.splitPair(FILTER_KEY_SEPARATOR).second }
    }
}
