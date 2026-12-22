package com.faire.seo

import com.faire.category.CategoryNames
import com.faire.category.CategoryTree
import com.faire.category.navigation.InactiveNavigationPathToActiveCategoryRedirectMap
import com.faire.category.navigation.LoggedOutOnlyCategoryRedirectMap
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.RetailerToken
import com.faire.common.containsIgnoreCase
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.QueryParameters
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.home.seo.CategoryPageUrlData
import com.faire.home.seo.getRequestedCategoryParts
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.search.options.MakerValueOption.Companion.OPTION_KEY_PREFIX
import com.faire.seo.support.BrandValueUtils
import com.faire.seo.support.CanonicalUrlConstants
import com.faire.seo.support.CanonicalUrlConstants.Companion.FILTERS_PARAM
import com.faire.seo.support.CanonicalUrlConstants.Companion.PAGE_PARAM
import com.faire.settings.Settings
import com.faire.settings.TaxonomySetting.ENABLE_LOGGED_IN_CATEGORY_REDIRECTS_260623
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
class CategoryRedirectChecker @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val navigationTreeService: NavigationTreeService,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) {
    fun willRedirect(categoryPageUrlData: CategoryPageUrlData): Boolean =
        willRedirectToNonCategoryPath(categoryPageUrlData) ||
            willRedirectToCategoryPath(categoryPageUrlData)

    private fun willRedirectToNonCategoryPath(categoryPageUrlData: CategoryPageUrlData): Boolean {
        return when {
            categoryPageUrlData.c1.equals(CategoryNames.GIFT_IDEAS, ignoreCase = true) -> true
            categoryPageUrlData.c1.equals(CategoryNames.ALL_PRODUCTS, ignoreCase = true) -> true
            categoryPageUrlData.c1.equals(CategoryNames.FAIRE_SOURCE, ignoreCase = true) -> true
            categoryPageUrlData.c2.equals(CategoryNames.FLASH_DEALS, ignoreCase = true) ||
                categoryPageUrlData.c3.equals(CategoryNames.FLASH_DEALS, ignoreCase = true) -> true
            else -> false
        }
    }

    private fun willRedirectToCategoryPath(categoryPageUrlData: CategoryPageUrlData): Boolean {
        val queryParams = actionScopedRequestInformation.getIfInScope()?.decodedQueryParams ?: QueryParameters.EMPTY
        val requestPathParts = categoryPageUrlData.getRequestedCategoryParts()

        val redirectBrandValue = categoryPageUrlData.brandValue?.let { CanonicalUrlConstants.brandValueToURLPath(it) }
            ?.let { BrandValueUtils.getCurrentCategoryPathBrandValue(it) }
            ?.lowercase()

        val redirectProductType = categoryPageUrlData.productType?.lowercase()
        val redirectAttributeNameSlug = categoryPageUrlData.attributeNameSlug?.lowercase()

        val redirect = findCategoryRedirectUrlIds(requestPathParts) ?: return true
        if (redirect.urlIds.isNotEmpty()) {
            return true
        }

        val pathBrandValueNeedsCorrection = categoryPageUrlData.brandValue?.replace("_", "-") != redirectBrandValue
        val queryParamsNeedCorrection = categoryRequestContainsBadQueryParams(queryParams)
        val productTypeNeedsCaseCorrection = categoryPageUrlData.productType != null &&
            categoryPageUrlData.productType != redirectProductType
        val attributeNameNeedsCaseCorrection = categoryPageUrlData.attributeNameSlug != null &&
            categoryPageUrlData.attributeNameSlug != redirectAttributeNameSlug

        return pathBrandValueNeedsCorrection ||
            queryParamsNeedCorrection ||
            productTypeNeedsCaseCorrection ||
            attributeNameNeedsCaseCorrection
    }

    private fun categoryRequestContainsBadQueryParams(queryParams: QueryParameters): Boolean {
        if (PAGE_PARAM in queryParams && !isPageNumberParamValid(queryParams)) return true

        return isMakerValueFiltersInvalid(queryParams.getAll(FILTERS_PARAM))
    }

    private fun isMakerValueFiltersInvalid(filters: List<String>): Boolean {
        return filters.any { filter ->
            filter.split(",").any { isMakerValueSubFilterInvalid(it) }
        }
    }

    private fun isMakerValueSubFilterInvalid(subFilter: String): Boolean {
        return if (subFilter.startsWith(OPTION_KEY_PREFIX)) {
            subFilter.substringAfter(OPTION_KEY_PREFIX).any { it.isUpperCase() }
        } else {
            false
        }
    }

    private fun isPageNumberParamValid(queryParams: QueryParameters): Boolean {
        val pageNumber = queryParams.getSingleOrNull(PAGE_PARAM)?.toLongOrNull() ?: return false
        return pageNumber >= 1L
    }

    private data class RedirectUrlIds(
        val urlIds: List<String>,
        val permanent: Boolean = true,
    )

    private fun findCategoryRedirectUrlIds(urlIds: List<String>): RedirectUrlIds? {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token
        val retailerTree = navigationTreeService.getTree(retailerToken, localeKey = LocaleKey.ENGLISH)

        if (settings.get(ENABLE_LOGGED_IN_CATEGORY_REDIRECTS_260623) &&
            RetailerSessionData.fromSessionData(sessionDataProvider.get()) != null
        ) {
            val loggedInRedirectUrlIds = getRedirectUrlIdsFromRedirectMap(
                navigationTree = retailerTree,
                urlIds = urlIds,
                categoryRedirectMapping = LoggedOutOnlyCategoryRedirectMap.CATEGORY_REDIRECTS,
            )
            if (loggedInRedirectUrlIds != null) {
                return RedirectUrlIds(loggedInRedirectUrlIds, permanent = false)
            }
        }

        val validCategoryUrlIds = getNormalizedUrlIdsInNavigationTree(
            navigationTree = retailerTree,
            urlIds = urlIds,
        )

        if (validCategoryUrlIds != null && validCategoryUrlIds != urlIds) {
            return RedirectUrlIds(validCategoryUrlIds)
        } else if (validCategoryUrlIds == urlIds) {
            return RedirectUrlIds(listOf())
        }

        val inactiveCategoryRedirectUrlIds = getRedirectUrlIdsFromRedirectMap(
            navigationTree = retailerTree,
            urlIds = urlIds,
            categoryRedirectMapping = InactiveNavigationPathToActiveCategoryRedirectMap.CATEGORY_REDIRECTS,
        )

        if (inactiveCategoryRedirectUrlIds != null) {
            return RedirectUrlIds(inactiveCategoryRedirectUrlIds)
        }

        return partialMatchCategoryUrlIdsInTree(retailerTree, urlIds)?.let { RedirectUrlIds(it) }
    }

    private fun getNormalizedUrlIdsInNavigationTree(navigationTree: CategoryTree, urlIds: List<String>): List<String>? {
        val validUrlIds: MutableList<String> = mutableListOf()
        var categoriesToSearch = navigationTree.categories
        for (urlId in urlIds) {
            val matchingCategory = categoriesToSearch.firstOrNull { it.urlId.equals(urlId, ignoreCase = true) }
            val matchingCategoryUrlId = matchingCategory?.urlId ?: return null
            validUrlIds.add(matchingCategoryUrlId)
            categoriesToSearch = matchingCategory.subCategories
        }
        return validUrlIds
    }

    private fun getRedirectUrlIdsFromRedirectMap(
        navigationTree: CategoryTree,
        urlIds: List<String>,
        categoryRedirectMapping: Map<String, List<String>>,
    ): List<String>? {
        val categoryNavigationPath = buildNavigationPath(urlIds)
        return categoryRedirectMapping.firstNotNullOfOrNull { entry ->
            val matchedEntry = entry.value.containsIgnoreCase(categoryNavigationPath)
            if (matchedEntry) {
                navigationTree.findCategoryByPathIdentifier(entry.key)?.let {
                    getUrlIdsForCategory(navigationTree, it)
                }
            } else {
                null
            }
        }
    }

    private fun buildNavigationPath(urlIds: List<String>): String = urlIds.joinToString("|")

    private fun getUrlIdsForCategory(retailerTree: CategoryTree, category: Category): List<String> {
        val parent = retailerTree.findParentCategory(category)
        val grandparent = parent?.let { retailerTree.findParentCategory(parent) }

        return listOfNotNull(grandparent?.urlId, parent?.urlId, category.urlId)
    }

    private fun partialMatchCategoryUrlIdsInTree(
        tree: CategoryTree,
        urlIds: List<String>,
    ): List<String>? {
        val matchedCategories = mutableListOf<Category>()
        for (urlId in urlIds) {
            if (matchedCategories.isEmpty()) {
                val c1 = tree.findTopLevelCategoryByUrlId(urlId, ignoreCase = true) ?: break
                matchedCategories.add(c1)
            } else {
                val subCategory = matchedCategories.last()
                    .subCategories
                    .firstOrNull { it.urlId.equals(urlId, ignoreCase = true) }
                    ?: break
                matchedCategories.add(subCategory)
            }
        }
        if (matchedCategories.isNotEmpty()) {
            return matchedCategories.map { it.urlId!! }
        }

        if (urlIds.size > 1) {
            val c2Category = tree.findSecondLevelGeneralCategoryByUrlId(urlIds[1])
            if (c2Category != null) {
                val c1 = tree.findParentCategory(c2Category)
                if (c1 == null || c1.type == Category.Type.PRODUCT) {
                    c1?.run { matchedCategories.add(this) }
                    matchedCategories.add(c2Category)
                    for (index in 2..<urlIds.size) {
                        val subCategory = matchedCategories.last()
                            .subCategories
                            .firstOrNull { it.urlId.equals(urlIds[index], ignoreCase = true) }
                            ?: break
                        matchedCategories.add(subCategory)
                    }
                    return matchedCategories.map { it.urlId!! }
                }
            }
        }
        return null
    }
}
