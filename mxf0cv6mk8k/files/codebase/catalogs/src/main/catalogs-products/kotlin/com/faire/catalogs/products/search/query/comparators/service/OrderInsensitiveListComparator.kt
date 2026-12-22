package com.faire.catalogs.products.search.query.comparators.service

import com.faire.multi_services.ShadowComparator
import com.faire.multi_services.ShadowResult

/**
 * A ShadowComparator for comparing lists where element order is not important.
 *
 * This comparator is useful for methods like getProductTaxonomyTypes where
 * the order of the returned taxonomy types doesn't matter, only their content.
 */
internal class OrderInsensitiveListComparator<T> : ShadowComparator<List<T>>() {
    override fun doCompare(localResult: List<T>, remoteResult: List<T>): ShadowResult {
        // Check if lists are same size
        if (localResult.size != remoteResult.size) {
            return ShadowResult(
                "List sizes don't match: local has ${localResult.size} " +
                    "items but remote has ${remoteResult.size} items",
            )
        }

        // Convert to sets to ignore order
        val localSet = localResult.toSet()
        val remoteSet = remoteResult.toSet()

        // Check if sets are equal (i.e., same elements regardless of order)
        if (localSet != remoteSet) {
            val localOnly = localSet - remoteSet
            val remoteOnly = remoteSet - localSet

            val diffs = mutableListOf<String>()

            if (localOnly.isNotEmpty()) {
                diffs.add("Elements only in local result: $localOnly")
            }

            if (remoteOnly.isNotEmpty()) {
                diffs.add("Elements only in remote result: $remoteOnly")
            }

            return ShadowResult(diffs)
        }

        return ShadowResult.empty
    }
}
