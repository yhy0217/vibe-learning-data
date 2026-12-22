package com.faire.layout.page_template

import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryTree
import com.faire.core.session.RequestInformation

internal object CatNavPageResolver {
    fun isEligibleForInfiniteScroll(
        categoryPathIdentifier: String?,
        navigationTree: CategoryTree?,
        requestInformation: RequestInformation?,
    ): Boolean {
        return categoryPathIdentifier != null &&
            !isMobileApp(requestInformation) &&
            !isReorderHubPath(categoryPathIdentifier) &&
            !isFaireSourceHubPath(categoryPathIdentifier) &&
            !isSeasonalHubPath(categoryPathIdentifier) &&
            !isBrandCategory(categoryPathIdentifier, navigationTree)
    }

    fun isEligibleForCatNavRedesign(
        categoryPathIdentifier: String?,
        navigationTree: CategoryTree?,
        requestInformation: RequestInformation?,
    ): Boolean {
        return !categoryPathIdentifier.isNullOrEmpty() &&
            !isMobileApp(requestInformation) &&
            !isReorderHubPath(categoryPathIdentifier) &&
            !isFaireSourceHubPath(categoryPathIdentifier) &&
            navigationTree?.findCategoryByPathIdentifier(categoryPathIdentifier) != null
    }

    fun isEligibleForScrollAwayFilterBar(categoryPathIdentifier: String?): Boolean =
        !isReorderHubPath(categoryPathIdentifier) && !isFaireSourceHubPath(categoryPathIdentifier)

    fun isBrandCategory(categoryPathIdentifier: String?, navigationTree: CategoryTree?): Boolean =
        categoryPathIdentifier != null &&
            navigationTree?.findCategoryByPathIdentifier(categoryPathIdentifier)?.isProductBased != true

    fun isFaireSourceHubPath(categoryPathIdentifier: String?): Boolean =
        categoryPathIdentifier == CategoryPathIdentifiers.FAIRE_SOURCE

    fun isReorderHubPath(categoryPathIdentifier: String?): Boolean =
        categoryPathIdentifier == CategoryPathIdentifiers.REORDER_HUB

    fun isSeasonalHubPath(categoryPathIdentifier: String?): Boolean =
        categoryPathIdentifier != null &&
            CategoryPathIdentifiers.SEASONAL_HUB_C1_PATH_IDENTIFIERS.any { seasonalHubPathIdentifier ->
                categoryPathIdentifier == seasonalHubPathIdentifier ||
                    categoryPathIdentifier.startsWith("$seasonalHubPathIdentifier|")
            }

    fun isMobileApp(requestInformation: RequestInformation?): Boolean =
        requestInformation?.isMobileApp == true
}
