package com.faire.layout.category_page.global_layout_recommenders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.OnClickEventNames
import com.faire.layout.category_page.constants.RetailerCategoryPageLayoutConstants.RETAILER_CATEGORY_PAGE_IDENTIFIERS
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.recommendations.data_providers.TrendingC3sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.Companion.DEFAULT_RETAILER_TOKEN
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.CategoryNameConfiguration
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Recommender for the logged out category page top C3-in-C1 carousel.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageTopC3InC1GlobalRecommender @Inject internal constructor(
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val trendingC3sByC1DynamoBackendDataProvider: TrendingC3sByC1DynamoBackendDataProvider,
    private val stringTranslator: StringTranslator,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(
        shuffleTokens = false,
    )

    /** Creates one placeholder grid element for each supported C1 category page. */
    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return RETAILER_CATEGORY_PAGE_IDENTIFIERS.map { pathIdentifier ->
            LayoutElement(
                displayPage = LayoutElement.DisplayPage.LOGGED_OUT_CATEGORY_PAGE,
                retailerIdentifier = LayoutElementIdentifier.ALL,
                categoryPageIdentifier = pathIdentifier,
                type = LayoutElement.Type.CATEGORY_NAV_TILE_CAROUSEL,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                onClickEventName = OnClickEventNames.TOP_C3_IN_C1_CATEGORIES_CAROUSEL,
                platform = LayoutElement.Platform.WEB,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null, // Doesn't contain product or brand tiles
                ),
            )
        }
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null
        val pathIdentifier = request.pathIdentifier ?: return null
        val category = context.navigationTree.findCategoryByNavigationPath(pathIdentifier) ?: return null

        if (!RETAILER_CATEGORY_PAGE_IDENTIFIERS.contains(pathIdentifier)) {
            return null
        }

        val tokenPopulatedLayoutElement = populateTokensForLayoutElement(
            layoutElement = layoutElement,
            context = context,
        ) ?: return null

        val categoryName = categoryMetaTagsFetcher.getCategoryName(
            pathIdentifier = pathIdentifier,
            categoryNameConfig = CategoryNameConfiguration.STANDARD_OVERRIDE,
            navigationTree = context.navigationTree,
        )
        val subcategoryCarouselText = stringTranslator.get(
            "layout.category_page.logged_out.top_c3_category_carousel_title",
            categoryName,
        )

        return tokenPopulatedLayoutElement.copy(
            mainText = subcategoryCarouselText,
        )
    }

    /** Loads and sanitizes trending C3 tokens for the current C1 and sets click-event metadata. */
    private fun populateTokensForLayoutElement(
        layoutElement: LayoutElement,
        context: LayoutCompilerContext,
    ): LayoutElement? {
        val categoryPathIdentifier = layoutElement.categoryPageIdentifier ?: return null
        val categoriesMap = trendingC3sByC1DynamoBackendDataProvider.getForLoggedOutRetailer(
            listOf(categoryPathIdentifier),
        )
        val c3Categories = categoriesMap[
            TrendingCategoriesDynamoBackendDataProvider.RetailerCategoryKey(
                retailerToken = DEFAULT_RETAILER_TOKEN,
                categoryPage = categoryPathIdentifier,
            ),
        ]?.asSequence().orEmpty()
            .mapNotNull { pathIdentifier ->
                context.navigationTree.findCategoryByPathIdentifier(pathIdentifier)?.pathIdentifier
            }
            .distinct()
            .toList()

        if (c3Categories.isEmpty()) {
            return null
        }

        return layoutElement.copy(
            tokens = c3Categories,
            onClickEventName = "${OnClickEventNames.TOP_C3_IN_C1_CLICK_EVENT_PREFIX}${layoutElement.categoryPageIdentifier!!}",
        )
    }
}
