package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val C4_TREE_LEVEL = 4

/** Recommender for the breadcrumb on the category page for logged-out users. */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageBreadcrumb @Inject internal constructor(
    private val loggedOutCategoryBannerHelper: LoggedOutCategoryBannerHelper,
    private val c4CategoryTreeNodesVisibilityResolver: C4CategoryTreeNodesVisibilityResolver,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.BREADCRUMB,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_BREADCRUMB,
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

        val category = request.pathIdentifier?.let { context.navigationTree.findCategoryByNavigationPath(it) }
        if ((category?.treeLevel ?: 0) >= C4_TREE_LEVEL &&
            !c4CategoryTreeNodesVisibilityResolver.isEnabled()
        ) {
            return null
        }

        return layoutElement.copy(
            categoryPageIdentifier = request.pathIdentifier,
        )
    }
}
