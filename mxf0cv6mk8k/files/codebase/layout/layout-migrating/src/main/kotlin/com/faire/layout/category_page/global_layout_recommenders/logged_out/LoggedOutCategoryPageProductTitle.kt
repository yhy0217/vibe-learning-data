package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageAiContentCache
import com.faire.layout_compiler.ComponentType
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
import com.faire.proto.data.CategoryPageLayoutRequest.PageType.NEW_PRODUCT_PAGE
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageProductTitle @Inject internal constructor(
    private val loggedOutCategoryBannerHelper: LoggedOutCategoryBannerHelper,
    private val stringTranslator: StringTranslator,
    private val loggedOutCategoryPageAiContentCache: LoggedOutCategoryPageAiContentCache,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.SIMPLE_TEXT_BANNER,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                platform = LayoutElement.Platform.WEB,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null

        val isVisible = if (request.pageType == NEW_PRODUCT_PAGE) {
            loggedOutCategoryBannerHelper.isC1BannerVisible(context, request)
        } else {
            loggedOutCategoryBannerHelper.isC1C2BannerVisible(context, request)
        }

        if (!isVisible) {
            return null
        }

        val productGridTitle = request.pathIdentifier?.let { pathIdentifier ->
            loggedOutCategoryPageAiContentCache.getAiContent(
                localeKey = localeKeyProvider.get(),
                pathIdentifier = pathIdentifier,
            )
        }?.productsGridTitleAiText ?: if (request.pageType == NEW_PRODUCT_PAGE) {
            stringTranslator.get("layout.category_page.logged_out.new_product_title")
        } else {
            stringTranslator.get("layout.category_page.logged_out.product_title")
        }

        return layoutElement.copy(
            categoryPageIdentifier = request.pathIdentifier,
            mainText = productGridTitle,
        )
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: LayoutElementRecommenderDataInterface,
        allRecommenderData: List<RecommenderData>,
    ): LayoutElementRecommenderDataInterface? {
        val otherBelowBreadcrumb = allRecommenderData.filter { element ->
            element.recommenderClassName != ownData.recommenderClassName &&
                element.placement == LayoutElement.Placement.BELOW_BREADCRUMB
        }
        val hasSimpleTextBanner = otherBelowBreadcrumb.any { it.type == ComponentType.SIMPLE_TEXT_BANNER }
        return if (hasSimpleTextBanner) null else ownData
    }
}
