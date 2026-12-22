package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.layout.OnClickEventNames
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageAiContentCache
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import com.faire.seo.ProductTypeFilterKeyResolver
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val C4_TREE_LEVEL = 4

private const val HERO_BANNER_MAIN_DESCRIPTION_KEY = "layout.category_page.logged_out.hero_banner.main_description"

/**
 * Recommender for the header banner on the category page for logged-out users.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageHeaderBanner @Inject internal constructor(
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val productTypeFilterKeyResolver: ProductTypeFilterKeyResolver,
    private val loggedOutCategoryBannerHelper: LoggedOutCategoryBannerHelper,
    private val stringTranslator: StringTranslator,
    private val loggedOutCategoryPageAiContentCache: LoggedOutCategoryPageAiContentCache,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val c4CategoryTreeNodesVisibilityResolver: C4CategoryTreeNodesVisibilityResolver,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.SIMPLE_TEXT_BANNER,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_HEADER_BANNER,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null

        if (!loggedOutCategoryBannerHelper.isC2AndDeeperBannerVisible(context, request)) {
            return null
        }

        val pathIdentifier = request.pathIdentifier ?: return null

        if (loggedOutCategoryBannerHelper.isGeneralC2OrC3Page(context, request)) {
            return null
        }

        val category = context.navigationTree.findCategoryByNavigationPath(pathIdentifier) ?: return null
        if ((category.treeLevel ?: 0) >= C4_TREE_LEVEL &&
            !c4CategoryTreeNodesVisibilityResolver.isEnabled()
        ) {
            return null
        }

        val navigationPath = context.navigationTree.findNavigationPath(pathIdentifier)
        val productTypeFilterKey = request.productType?.let { productType ->
            productTypeFilterKeyResolver.resolveFilterKeyForCategory(navigationPath, productType)
        }
        val filterKeys = listOfNotNull(productTypeFilterKey) +
            request.filterKeys +
            listOf(NAVIGATION_PATH_PREFIX + navigationPath)
        val categoryMetadata = categoryMetaTagsFetcher.getCategoryMetadata(
            filterKeys = filterKeys,
            localeKey = context.localeKey,
            navigationTree = context.navigationTree,
        )
        val descriptionText = loggedOutCategoryPageAiContentCache.getAiContent(
            localeKey = localeKeyProvider.get(),
            pathIdentifier = pathIdentifier,
        )?.subtitleAiText ?: stringTranslator.get(HERO_BANNER_MAIN_DESCRIPTION_KEY)

        return layoutElement.copy(
            categoryPageIdentifier = pathIdentifier,
            mainText = categoryMetaTagsFetcher.getH1(categoryMetadata),
            descriptionText = descriptionText,
        )
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: LayoutElementRecommenderDataInterface,
        allRecommenderData: List<RecommenderData>,
    ): LayoutElementRecommenderDataInterface? {
        val hasC4HeroProductCollage = allRecommenderData.any { data ->
            data.onClickEventName == OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_HEADER_BANNER
        }
        return if (hasC4HeroProductCollage) null else ownData
    }
}
