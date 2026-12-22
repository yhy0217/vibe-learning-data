package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.getOrDefault
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.LocaleKey
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.FilterPill
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.seo.BrandValueFilterProcessor
import com.faire.seo.SearchBannersFilterSectionCache
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Recommender for filter pill banner on the category page for logged-out users.
 * This provides brand value filter pills (e.g., "Eco-Friendly", "Handmade", "Women Owned")
 * that logged out users can use to refine their browsing experience.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageFilterPillBannerRecommender @Inject internal constructor(
    private val searchBannersFilterSectionCache: SearchBannersFilterSectionCache,
    private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val brandValueFilterProcessor: BrandValueFilterProcessor,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.SEARCH_FILTER_PILLS,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_FILTER_PILL_BANNER,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null
        val pathIdentifier = request.pathIdentifier ?: return null
        val localeKey = localeKeyProvider.get()

        // Get brand value filter section from the cache
        val brandValueFilterSection = searchBannersFilterSectionCache.getProductFirstBrandValueFilterSection(
            pathIdentifier = pathIdentifier,
            localeKey = localeKey,
            isNewProductCategoryPage = false,
        ) ?: return null

        val userSessionCountry = userSessionLocationProvider.getOrDefault().country
        val filterOptions = brandValueFilterProcessor.filterAndReorderBrandValueOptions(
            filterSection = brandValueFilterSection,
            userCountry = userSessionCountry,
            minimumResultsCount = BrandValueFilterProcessor.DEFAULT_MINIMUM_BRAND_VALUE_PRODUCT_AMOUNT,
        )

        if (filterOptions.size < BrandValueFilterProcessor.MINIMUM_PILLS_TO_SHOW) {
            return null
        }

        val filterPillData = filterOptions.map { option ->
            LayoutElementData(
                filterPill = FilterPill(
                    filterKey = option.key,
                    mainText = option.displayName,
                ),
            )
        }

        return layoutElement.copy(
            categoryPageIdentifier = pathIdentifier,
            layoutElementData = filterPillData,
        )
    }
}
