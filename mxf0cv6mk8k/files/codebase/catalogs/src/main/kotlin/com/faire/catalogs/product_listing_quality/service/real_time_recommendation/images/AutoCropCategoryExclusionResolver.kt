package com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images

/**
 * Resolves whether a product is excluded from auto-crop recommendations based on its category tree
 * path identifiers.
 */
internal object AutoCropCategoryExclusionResolver {
    /**
     * Returns true if any of [productPathIdentifiers] is the same as, or a descendant of, any
     * identifier in [excludedAncestorPathIdentifiers]. Path identifiers are "|"-delimited category
     * ancestor chains (e.g. "home_living|kitchen_tabletop"), so linking an ancestor category excludes
     * all of its descendant categories as well.
     */
    fun isExcluded(
        productPathIdentifiers: List<String>,
        excludedAncestorPathIdentifiers: List<String>,
    ): Boolean {
        return productPathIdentifiers.any { pathIdentifier ->
            excludedAncestorPathIdentifiers.any { ancestor -> pathIdentifier.isSameOrDescendantOf(ancestor) }
        }
    }

    private fun String.isSameOrDescendantOf(ancestor: String): Boolean {
        return this.equals(ancestor, ignoreCase = true) || this.startsWith("$ancestor|", ignoreCase = true)
    }
}
