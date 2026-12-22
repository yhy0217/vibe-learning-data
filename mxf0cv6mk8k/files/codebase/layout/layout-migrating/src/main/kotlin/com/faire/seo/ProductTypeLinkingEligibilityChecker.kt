package com.faire.seo

import com.faire.category.navigation.NavigationTreeService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.seo.settings.ProductTypeLinkingSetting.MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Determines whether a product-type URL should be linkable based on cat-nav inventory for the
 * taxonomy type under a C3 category, mirroring brand-value minimum product thresholds.
 *
 * Callers resolve [c3PathIdentifier] and [taxonomyTypeGroupName] (e.g. via navigation tree and
 * [ProductTypeSlugToGroupNameCache]) before invoking this checker.
 */
@Singleton
@TagProductArea(ProductArea.SEO)
class ProductTypeLinkingEligibilityChecker @Inject internal constructor(
    private val searchBannersFilterSectionCache: SearchBannersFilterSectionCache,
    private val settings: Settings,
    private val navigationTreeService: NavigationTreeService,
) {
    fun isEligibleForLinking(
        c3PathIdentifier: String,
        taxonomyTypeGroupName: String,
        localeKey: LocaleKey,
        isNewProductCategoryPage: Boolean = false,
    ): Boolean {
        if (!hasDistinctNameFromC3Parent(c3PathIdentifier, taxonomyTypeGroupName)) {
            return false
        }
        return meetsMinimumProductCount(
            categoryPathIdentifier = c3PathIdentifier,
            taxonomyTypeGroupName = taxonomyTypeGroupName,
            localeKey = localeKey,
            isNewProductCategoryPage = isNewProductCategoryPage,
        )
    }

    fun meetsMinimumProductCount(
        categoryPathIdentifier: String,
        taxonomyTypeGroupName: String,
        localeKey: LocaleKey,
        isNewProductCategoryPage: Boolean = false,
    ): Boolean {
        val minimum = settings.get(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING)
        if (minimum <= 0) {
            return true
        }

        val productCount = try {
            searchBannersFilterSectionCache.getProductCountForTaxonomyType(
                pathIdentifier = categoryPathIdentifier,
                groupName = taxonomyTypeGroupName,
                localeKey = localeKey,
                isNewProductCategoryPage = isNewProductCategoryPage,
            )
        } catch (_: Exception) {
            return false
        }

        return productCount >= minimum.toLong()
    }

    private fun hasDistinctNameFromC3Parent(
        c3PathIdentifier: String,
        taxonomyTypeGroupName: String,
    ): Boolean {
        return try {
            // Use the unfiltered tree so sitemap and other unfiltered callers still apply the name guard
            // for C3s that are absent from the filtered navigation tree.
            val category = navigationTreeService.getUnfilteredTree(localeKey = LocaleKey.ENGLISH)
                .findCategoryByPathIdentifier(c3PathIdentifier)
                ?: return true
            !hasSameNameAsC3Parent(
                c3CategoryEnglishDisplayName = category.englishName,
                c3CategoryUniqueDisplayName = category.uniqueDisplayName,
                taxonomyTypeGroupName = taxonomyTypeGroupName,
            )
        } catch (_: Exception) {
            // Fail open: a transient tree failure should not take down all product-type linking.
            true
        }
    }

    private fun hasSameNameAsC3Parent(
        c3CategoryEnglishDisplayName: String?,
        c3CategoryUniqueDisplayName: String?,
        taxonomyTypeGroupName: String,
    ): Boolean {
        if (c3CategoryEnglishDisplayName.equals(taxonomyTypeGroupName, ignoreCase = true)) {
            return true
        }
        return c3CategoryUniqueDisplayName?.equals(taxonomyTypeGroupName, ignoreCase = true) == true
    }
}
