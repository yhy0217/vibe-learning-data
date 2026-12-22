package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.category.CategoryNames
import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryTreeService
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getImagesByTagPrefix
import com.faire.core.protos.selfAndDescendants
import com.faire.core.session.RequestInformation
import com.faire.images.ImageTags.SHOWROOM_CATEGORY_C2_PAGE_TITLE_IMAGE_TAG_PREFIX
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.recommendations.ApparelPreorderableProductUtils
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val C1_CATEGORY_LEVEL = 1
private const val C2_CATEGORY_LEVEL = 2
private const val C4_CATEGORY_LEVEL = 4
private const val SHOP_SHOWROOM_TEXT_ID = "categories.shop_showroom"

/**
 * Recommender for the showroom entry point banner on logged-out apparel category pages.
 * This banner encourages users to explore the showroom from apparel C2 and deeper categories. Real C4 (and
 * deeper) category pages are gated behind [C4CategoryTreeNodesVisibilityResolver].
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageShowroomEntryPointBannerRecommender @Inject internal constructor(
    private val categoryTreeService: CategoryTreeService,
    private val apparelPreorderableProductUtils: ApparelPreorderableProductUtils,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val c4CategoryTreeNodesVisibilityResolver: C4CategoryTreeNodesVisibilityResolver,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        // This banner is only for web, not mobile app
        if (requestInformationProvider.getIfInScope()?.isMobileApp == true) {
            return listOf()
        }

        // Get all apparel categories from the tree
        val categoryTree = categoryTreeService.getTree()
        val includeCategoriesBeyondC3 = c4CategoryTreeNodesVisibilityResolver.isEnabled()

        val apparelCategories = categoryTree.generalCategories
            .flatMap { c1Category ->
                c1Category.subCategories
                    .filter { c2Category ->
                        c2Category.pathIdentifier?.let(apparelPreorderableProductUtils::isApparelPathIdentifier) ?: false
                    }
                    .flatMap { c2Category ->
                        val apparelCategoryPages = if (includeCategoriesBeyondC3) {
                            c2Category.selfAndDescendants()
                        } else {
                            listOf(c2Category) + c2Category.subCategories
                        }
                        apparelCategoryPages.mapNotNull { it.pathIdentifier }
                    }
            }
            .toMutableSet()

        return apparelCategories.map { pathIdentifier ->
            LayoutElement(
                displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
                categoryPageIdentifier = pathIdentifier,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                type = LayoutElement.Type.MID_PRICE_POINT_PLUS_PAGE_TITLE,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_SHOWROOM_ENTRY_POINT_BANNER,
            )
        }
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null
        val pathIdentifier = request.pathIdentifier ?: return null

        val navigationTree = context.navigationTree
        val category = navigationTree.findCategoryByPathIdentifier(pathIdentifier) ?: return null
        val categoryPathIdentifier = category.pathIdentifier ?: return null

        // Real C4 (and deeper) category pages are only surfaced once the C4 category tree node setting is enabled.
        if ((category.treeLevel ?: 0) >= C4_CATEGORY_LEVEL &&
            !c4CategoryTreeNodesVisibilityResolver.isEnabled()
        ) {
            return null
        }

        // Only show the banner on apparel C2 and deeper category pages.
        val isApparelCategory = apparelPreorderableProductUtils.isApparelPathIdentifier(categoryPathIdentifier)
        if (!isApparelCategory || category.treeLevel == C1_CATEGORY_LEVEL) {
            return null
        }

        // The banner always shows the apparel C2 ancestor's curated showroom imagery, regardless of page depth.
        val c2Images = navigationTree.findPathCategoriesByPathIdentifier(categoryPathIdentifier)
            .firstOrNull { it.treeLevel == C2_CATEGORY_LEVEL }
            ?.getImagesByTagPrefix(SHOWROOM_CATEGORY_C2_PAGE_TITLE_IMAGE_TAG_PREFIX, logOnMiss = false)
            ?: listOf()

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        return layoutElement.copy(
            mainText = stringTranslator.get("showroom.c2_category_page_title_banner.main_text"),
            descriptionText = stringTranslator.get("showroom.category_page_title_banner.description_text"),
            images = c2Images,
            ctaText = stringTranslator.get(SHOP_SHOWROOM_TEXT_ID),
            ctaLink = urlFactory.categoryPage(CategoryNames.SHOWROOM).encodedPath,
            categoryPathIdentifier = CategoryPathIdentifiers.SHOWROOM,
            backgroundColor = null,
        )
    }
}
