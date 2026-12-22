package com.faire.layout.category_page.utils

import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.BESTSELLERS
import com.faire.category.CategoryPathIdentifiers.CUSTOM_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.NEW_BRANDS
import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.PLUS_SIZE
import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryPathIdentifiers.TRENDING_PRODUCTS
import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.localization.StringTranslator
import com.faire.promotional_events.PromotionalEventsService
import com.faire.proto.data.Category
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.NO_OP_LAYOUT_ELEMENT
import com.faire.search.options.MakerValueOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val TITLE_BANNER_ELEMENT_TYPES = setOf(
    LayoutElement.Type.MULTI_IMAGE_TITLE_BANNER,
    LayoutElement.Type.COMMUNITY_CATEGORY_BANNER,
    LayoutElement.Type.FULL_WIDTH_IMAGE_BANNER,
)

/** Provides titles for browse pages */
@Singleton
internal class BrowsePageTitleProvider @Inject internal constructor(
    private val categoryPageSubheaderProvider: CategoryPageSubheaderProvider,
    private val stringTranslator: StringTranslator,
    private val promotionalEventsService: PromotionalEventsService,
) {
    /**
     * Data class for title section
     */
    data class TitleSection(
        val title: String,
        val subtitle: String?,
    )

    fun getPageTitleSection(
        pathIdentifier: String,
        filterKeys: List<String>,
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
        navigationTree: CategoryTree,
        retailerToken: Token<RETAILER>? = null,
    ): TitleSection? {
        val category = navigationTree.findCategoryByNavigationPath(pathIdentifier) ?: return null
        val nonEmptyComponents = layoutElementOrSduiComponents.filter {
            it.layoutElement?.type != NO_OP_LAYOUT_ELEMENT || it.sduiComponent != null
        }
        if (shouldHidePageTitleSection(nonEmptyComponents)) return null

        val title = getPageTitle(category, navigationTree, filterKeys, retailerToken) ?: return null
        val subtitle = getSubtitle(category, navigationTree)

        return TitleSection(title = title, subtitle = subtitle)
    }

    private fun shouldHidePageTitleSection(layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>): Boolean {
        val excludedElementTypes = TITLE_BANNER_ELEMENT_TYPES

        return layoutElementOrSduiComponents.any { item ->
            val hasExcludedBannerType = item.layoutElement?.type in excludedElementTypes ||
                item.sduiComponent?.loggingData?.componentType in excludedElementTypes.mapToSet { it.name }

            val hasSduiBannerComponent = item.sduiComponent?.bannerComponent != null

            hasExcludedBannerType || hasSduiBannerComponent
        }
    }

    private fun getPageTitle(
        category: Category,
        navigationTree: CategoryTree,
        filterKeys: List<String>,
        retailerToken: Token<RETAILER>?,
    ): String? {
        val parentCategory by lazy { navigationTree.findParentCategory(category) }

        val pathIdentifier = category.pathIdentifier!!
        val ecoFriendlyCategoryName by lazy {
            parentCategory?.let { "${it.name} | ${category.name}" } ?: category.name
        }

        return when {
            pathIdentifier.startsWith("$BESTSELLERS|") ->
                category.name?.let { stringTranslator.get("layout.category_page_best_seller_c1.title", it) }
            pathIdentifier.endsWith("|$BESTSELLERS") ->
                parentCategory?.name?.let { stringTranslator.get("layout.category_page_best_seller_c1.title", it) }
            pathIdentifier.startsWith("$CUSTOM_PRODUCTS|") ->
                category.name?.let { stringTranslator.get("layout.category_page_custom_hub_c2_c3.title", it) }
            pathIdentifier.startsWith("$SALE|") ->
                category.name?.lowercase()?.let { stringTranslator.get("layout.category_page_sale_hub_c2_c3.title", it) }
            pathIdentifier.endsWith(ECO_FRIENDLY_PRODUCTS) -> ecoFriendlyCategoryName
            pathIdentifier.startsWith("$SHOWROOM|") ->
                category.name?.let { "${stringTranslator.get("email_subgroup.showroom.title")} | $it" }
            pathIdentifier.startsWith("$PLUS_SIZE|") -> category.uniqueDisplayName ?: category.name
            pathIdentifier.equals(ALL_BRANDS, ignoreCase = true) ->
                if (MarketPhaseChecker.isDuringMarket(promotionalEventsService, retailerToken)) {
                    null
                } else {
                    getAllBrandsTitle(filterKeys) ?: category.name
                }
            pathIdentifier.startsWith("$NEW_PRODUCTS|") ->
                category.name?.let { stringTranslator.get("layout.category_page_new_in_c3.title", it) }
            pathIdentifier.endsWith("|$NEW_PRODUCTS") ->
                parentCategory?.name?.let { stringTranslator.get("layout.category_page_new_in_c3.title", it) }
            pathIdentifier.startsWith("$NEW_BRANDS|") ->
                category.name?.let { stringTranslator.get("layout.category_page_new_brands_in_category.title", it) }
            pathIdentifier.startsWith("$TRENDING_PRODUCTS|") ->
                category.name?.let { stringTranslator.get("layout.category_page_trending_in_c3.title", it) }
            pathIdentifier.startsWith("$LOCAL_PRODUCTS|") ->
                category.name?.let { categoryName ->
                    stringTranslator.get(
                        "layout.category_page_local_in_c2_c3.title",
                        mapOf("categoryName" to categoryName),
                    )
                }
            else -> category.name
        }
    }

    private fun getAllBrandsTitle(filterKeys: List<String>): String? {
        // Extract maker_value filter keys and get their display names
        val makerValueFilterKeys = filterKeys.filter { it.startsWith(MakerValueOption.OPTION_KEY_PREFIX) }

        if (makerValueFilterKeys.isEmpty()) {
            return null
        }

        // Get display names for each maker value option and sort alphabetically
        val displayNames = makerValueFilterKeys
            .asSequence()
            .mapNotNull { filterKey -> MakerValueOption.from(filterKey) }
            .map { option -> option.displayName(retailer = null, stringTranslator = stringTranslator) }
            .sorted()
            .toList()

        return if (displayNames.isNotEmpty()) {
            displayNames.joinToString(", ")
        } else {
            null
        }
    }

    private fun getSubtitle(
        category: Category,
        navigationTree: CategoryTree,
    ): String? {
        val parentCategory by lazy { navigationTree.findParentCategory(category) }
        val pathIdentifier = category.pathIdentifier!!
        val subHeader = categoryPageSubheaderProvider.getSubHeader(pathIdentifier)
        return when {
            // TODO(Tom Ma): Move these logic into categoryPageSubheaderProvider if SDUI migration rollout
            subHeader != null -> subHeader
            pathIdentifier.startsWith("$NEW_PRODUCTS|") ->
                category.name?.let { stringTranslator.get("categories.new_products.subheader", it) }
            pathIdentifier.endsWith("|$NEW_PRODUCTS") ->
                parentCategory?.name?.let { stringTranslator.get("categories.new_products.subheader", it) }
            else -> null
        }
    }
}
