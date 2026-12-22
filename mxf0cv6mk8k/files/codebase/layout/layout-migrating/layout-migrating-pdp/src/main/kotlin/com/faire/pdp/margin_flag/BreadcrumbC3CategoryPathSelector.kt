package com.faire.pdp.margin_flag

import com.faire.common.mapToSet

private const val PATH_IDENTIFIER_DELIMITER = "|"
private const val C3_DEPTH = 3

/**
 * Picks the C3 of the product's PDP breadcrumb: of the C3s its breadcrumb category paths are, or sit under, the
 * alphabetically first. The category queries return paths in no set order, so sorting keeps the pick the same across
 * reads and services. The batch writes a median row for every C3 (its own, or the C2 fallback), so the picked C3
 * always has the benchmark the doc asks for.
 */
internal object BreadcrumbC3CategoryPathSelector {
    fun select(breadcrumbPathIdentifiers: List<String>, c3PathIdentifiers: Set<String>): String? {
        val normalizedC3PathIdentifiers = c3PathIdentifiers.mapToSet { it.lowercase() }
        return breadcrumbPathIdentifiers
            .map { threeSegmentAncestor(it.lowercase()) }
            .filter { it in normalizedC3PathIdentifiers }
            .minOrNull()
    }

    private fun threeSegmentAncestor(pathIdentifier: String): String {
        return pathIdentifier.split(PATH_IDENTIFIER_DELIMITER).take(C3_DEPTH).joinToString(PATH_IDENTIFIER_DELIMITER)
    }
}
