package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.browse.algotorial.util.HexColor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getUniqueDisplayName
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Marketing banner for general C2 and C3 category pages.
 * Only applies to true category C2/C3 pages (excludes New Products, New Brands, Showroom, product-type pages, etc.).
 * Image is read from the category node tagged with [CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG].
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryC2AndC3HeaderBannerRecommender @Inject internal constructor(
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val stringTranslator: StringTranslator,
    private val loggedOutCategoryBannerHelper: LoggedOutCategoryBannerHelper,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.MARKETING_BANNER,
                placement = LayoutElement.Placement.ABOVE_TITLE,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C2_HEADER_BANNER,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null

        val pathIdentifier = request.pathIdentifier ?: return null
        val isC3Page = loggedOutCategoryBannerHelper.isGeneralC3HeroPageAndRecordAssignment(context, request)
        val isC2Page = loggedOutCategoryBannerHelper.isGeneralC2Page(
            pathIdentifier = pathIdentifier,
            categoryTree = context.categoryTree,
        )
        if (!isC2Page && !isC3Page) {
            return null
        }

        val category = context.navigationTree.findCategoryByNavigationPath(pathIdentifier) ?: return null
        val navigationPath = context.navigationTree.findNavigationPath(pathIdentifier)
        val categoryMetadata = categoryMetaTagsFetcher.getCategoryMetadata(
            filterKeys = request.filterKeys + listOf(NAVIGATION_PATH_PREFIX + navigationPath),
            localeKey = context.localeKey,
            navigationTree = context.navigationTree,
        )

        val categoryName = category.getUniqueDisplayName().lowercase()
        val descriptionText = stringTranslator.get(
            "layout.category_page.logged_out.c2_hero_banner.description",
            categoryName,
        )

        val onClickEventName = if (isC3Page) {
            OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C3_HEADER_BANNER
        } else {
            OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C2_HEADER_BANNER
        }

        return layoutElement.copy(
            categoryPageIdentifier = pathIdentifier,
            mainText = categoryMetaTagsFetcher.getH1(categoryMetadata),
            descriptionText = descriptionText,
            backgroundColor = C2HeaderStyleResolver.backgroundHexColor(pathIdentifier).hexcode,
            mainTextColor = HexColor.WHITE.hexcode,
            images = listOfNotNull(C2HeaderStyleResolver.bannerImage(category)),
            onClickEventName = onClickEventName,
        )
    }
}
