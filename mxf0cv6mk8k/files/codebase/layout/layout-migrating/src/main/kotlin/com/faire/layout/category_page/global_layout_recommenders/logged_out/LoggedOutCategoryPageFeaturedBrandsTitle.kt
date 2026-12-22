package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.layout.OnClickEventNames
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageAiContentCache
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.LocaleKey
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Recommender for the featured brands title on the category page for logged-out users.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageFeaturedBrandsTitle @Inject internal constructor(
    private val loggedOutCategoryPageAiContentCache: LoggedOutCategoryPageAiContentCache,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.SIMPLE_TEXT_BANNER,
                placement = LayoutElement.Placement.ABOVE_FOOTER,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_FEATURED_BRANDS_TITLE,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null
        val pathIdentifier = request.pathIdentifier ?: return null

        val featuredBrandsTitle = loggedOutCategoryPageAiContentCache.getAiContent(
            localeKey = localeKeyProvider.get(),
            pathIdentifier = pathIdentifier,
        )?.featuredBrandsTitleAiText ?: return null

        return layoutElement.copy(
            categoryPageIdentifier = pathIdentifier,
            mainText = featuredBrandsTitle,
        )
    }
}
