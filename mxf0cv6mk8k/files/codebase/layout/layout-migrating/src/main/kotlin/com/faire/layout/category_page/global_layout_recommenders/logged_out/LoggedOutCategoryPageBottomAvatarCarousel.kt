package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.category.navigation.NavigationTreeMigrationUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LoggedOutCategoryPillsUtils
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutRequest.PageType.NEW_PRODUCT_PAGE
import com.faire.proto.data.LayoutElement
import com.faire.search.options.MakerValueOption
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher.Companion.ValueNameData
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val C4_TREE_LEVEL = 4

/**
 * Recommender for the bottom avatar carousel on the category page for logged-out users.
 * Returns category pills, resolved relative to the current node's depth:
 * c1 -> nothing is returned
 * c2 -> sibling categories
 * c3 -> sibling categories + parent-level categories
 * c4 and deeper -> sibling categories + parent-level categories, only when
 *   [com.faire.taxonomy.TaxonomyCoreSettings.ENABLE_USING_C4_CATEGORY_TREE_NODES_LOGGED_OUT_260918] is enabled
 *
 * Sibling pills come from the current node's parent's children; parent pills come from its
 * grandparent's children. This walk is leaf-relative, so it generalizes to any tree depth.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageBottomAvatarCarousel @Inject internal constructor(
    private val loggedOutCategoryPillsUtils: LoggedOutCategoryPillsUtils,
    private val navigationTreeMigrationUtils: NavigationTreeMigrationUtils,
    private val stringTranslator: StringTranslator,
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val c4CategoryTreeNodesVisibilityResolver: C4CategoryTreeNodesVisibilityResolver,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.AVATAR_CAROUSEL,
                placement = LayoutElement.Placement.BOTTOM,
                platform = LayoutElement.Platform.WEB,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null

        if (request.pageType == NEW_PRODUCT_PAGE) {
            return null
        }

        val pathIdentifier = request.pathIdentifier ?: return null

        return getBottomAvatarCarouselLayoutElement(
            pathIdentifier = pathIdentifier,
            layoutCompilerContext = context,
            request = request,
        )
    }

    private fun getBottomAvatarCarouselLayoutElement(
        pathIdentifier: String,
        layoutCompilerContext: LayoutCompilerContext,
        request: CategoryPageLayoutRequest,
    ): LayoutElement? {
        // TODO there are some conditions on FE to not render this, should match here.
        val category = layoutCompilerContext.navigationTree.findCategoryByNavigationPath(pathIdentifier) ?: return null

        if (category.pathIdentifier?.let { navigationTreeMigrationUtils.isAllBrandsCategory(it) } == true) {
            return loggedOutCategoryPillsUtils.getBottomCarouselForAllProducts(layoutCompilerContext)
        }

        // c1s do not get this
        if (category.treeLevel == 1) {
            return null
        }

        if ((category.treeLevel ?: 0) >= C4_TREE_LEVEL &&
            !c4CategoryTreeNodesVisibilityResolver.isEnabled()
        ) {
            return null
        }

        val categoryChain = layoutCompilerContext.navigationTree.findPathCategoriesByPathIdentifier(pathIdentifier)
        val parentCategory = categoryChain.dropLast(1).last()
        val grandParentCategory = categoryChain.dropLast(2).lastOrNull()

        val siblingCategories = parentCategory.subCategories.filterNot { it.pathIdentifier == category.pathIdentifier }

        // this is to avoid having new brands/new products pills surfacing twice in parentCategoires and siblingCategories.
        val parentCategories = grandParentCategory?.subCategories?.filterNot { it.pathIdentifier!!.contains("new") }

        val pathIdentifierToAncestors = siblingCategories.associate { it.pathIdentifier!! to categoryChain.dropLast(1) } +
            (parentCategories?.associate { it.pathIdentifier!! to categoryChain.dropLast(2) } ?: mapOf())

        val valueNameData = categoryMetaTagsFetcher.getCategoryBrandValueData(
            layoutCompilerContext.localeKey,
            filterKeys = request.filterKeys,
        )

        val baseTitle = stringTranslator.get(
            "layout.category_pills.main_title_with_category",
            (grandParentCategory ?: parentCategory).name!!,
        )

        val mainText = if (valueNameData != null) {
            "$baseTitle • ${valueNameData.sentenceCase}"
        } else {
            baseTitle
        }

        return loggedOutCategoryPillsUtils.buildBottomCarousel(
            pathIdentifier = pathIdentifier,
            layoutElementData = loggedOutCategoryPillsUtils.buildCarouselData(
                categories = siblingCategories + (parentCategories ?: listOf()),
                pathIdentifierToAncestors = pathIdentifierToAncestors,
                brandValueName = maybeGetBrandValueName(valueNameData, request.filterKeys),
            ),
            mainText = mainText,
        )
    }

    private fun maybeGetBrandValueName(valueNameData: ValueNameData?, filterKeys: List<String>): String? {
        if (valueNameData == null) return null

        val brandValueFilter = filterKeys.firstOrNull { it.startsWith(MakerValueOption.OPTION_KEY_PREFIX) }
        return brandValueFilter?.let { MakerValueOption.from(it) }?.name
    }
}
