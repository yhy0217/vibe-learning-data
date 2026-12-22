package com.faire.layout.logged_out.category_page.top_brands

import com.faire.category.CategoryTree
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.localization.StringTranslator
import com.faire.proto.data.LayoutElement
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.CategoryNameConfiguration
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DEFAULT_LOCALE_KEY = "default"
private const val MAIN_TEXT_STRING_KEY = "layout.category_page.logged_out.top_gmv_brands_grid.main_text"
private val logger = Logger.getLogger(ProductArea.LOGGED_OUT_RETAILERS)

/**
 * Shared populator for the logged-out top GMV brands grid `LayoutElement` used by both
 * `LoggedOutCategoryPageTopGmvBrandsGridRecommender` (monolith) and
 * `LoggedOutStoreTypePageTopGmvBrandsGridRecommender` (layout service).
 *
 * Both surfaces resolve a navigation path (the category page reads it from the request, the
 * store-type page maps it from the Google store type) and then need the same downstream pipeline:
 * category-tree lookup via [CategoryTree.findCategoryByNavigationPath], top-brands Dynamo lookup,
 * curated-then-ranked token selection, and main-text resolution. Each recommender owns the
 * surface-specific bits — display page, on-click event, brand surface container, any feature-flag
 * gating, and any additional path-identifier validation — and delegates the shared pipeline to
 * [populate].
 *
 * Failure logs use a single unified message format and include a `surface` field set by the
 * caller, so a triager can attribute a `TopGmvBrandsGrid: removed` warn to the specific
 * recommender that produced it.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutTopGmvBrandsGridLayoutElementPopulator @Inject internal constructor(
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val topCategoryBrandsByGmvDynamoProvider: TopCategoryBrandsByGmvDynamoProvider,
    private val stringTranslator: StringTranslator,
) {
    /**
     * Populate [layoutElement] with the category page identifier, main text and selected brand
     * tokens for the given [navigationPath], or return `null` when the recommender should drop the
     * element (missing nav-tree entry, missing Dynamo row, or empty selection).
     *
     * [navigationPath] is the route input passed to [CategoryTree.findCategoryByNavigationPath]
     * (e.g. `Food & Drink` or `home_living|bedding`). It is distinct from a category's
     * `pathIdentifier`, which is the canonical slug returned by the navigation tree and used for
     * Dynamo lookups downstream.
     *
     * [surface] is a short caller identifier (e.g. `"category_page"`, `"store_type_page"`)
     * included in every failure log so triagers can attribute warns to the specific recommender.
     */
    fun populate(
        layoutElement: LayoutElement,
        navigationPath: String,
        context: LayoutCompilerContext,
        surface: String,
    ): LayoutElement? {
        val category = context.navigationTree.findCategoryByNavigationPath(navigationPath)
        if (category == null) {
            logger.warn(
                "TopGmvBrandsGrid: removed — navigation tree lookup failed",
                mapOf("surface" to surface, "navigationPath" to navigationPath),
            )
            return null
        }
        val categoryPathIdentifier = category.pathIdentifier?.takeIf { it.isNotBlank() }
        if (categoryPathIdentifier == null) {
            logger.warn(
                "TopGmvBrandsGrid: removed — category has no path identifier",
                mapOf("surface" to surface, "navigationPath" to navigationPath),
            )
            return null
        }

        // The S3 feed and backfill currently write only the default locale row; read that key until
        // locale-specific ranked-brand rows are available in Dynamo.
        val topBrands = topCategoryBrandsByGmvDynamoProvider.get(categoryPathIdentifier, DEFAULT_LOCALE_KEY)
        val selectedBrandTokens = topBrands?.let { brands ->
            selectTopBrandTokens(
                curatedBrandTokens = brands.curatedBrandTokens,
                rankedBrandTokens = brands.rankedBrandTokens,
                maxBrandCount = BRAND_FETCH_COUNT,
            )
        } ?: listOf()
        if (selectedBrandTokens.isEmpty()) {
            logger.warn(
                "TopGmvBrandsGrid: removed — no DynamoDB data",
                mapOf(
                    "surface" to surface,
                    "navigationPath" to navigationPath,
                    "categoryPathIdentifier" to categoryPathIdentifier,
                ),
            )
            return null
        }
        val categoryName = categoryMetaTagsFetcher.getCategoryName(
            pathIdentifier = categoryPathIdentifier,
            categoryNameConfig = CategoryNameConfiguration.STANDARD_OVERRIDE,
            navigationTree = context.navigationTree,
            useSentenceCaseForNonEnglish = true,
        )
        return layoutElement.copy(
            categoryPageIdentifier = navigationPath,
            mainText = stringTranslator.get(
                MAIN_TEXT_STRING_KEY,
                mapOf("categoryName" to categoryName),
            ),
            tokens = selectedBrandTokens,
        )
    }

    private fun selectTopBrandTokens(
        curatedBrandTokens: List<String>,
        rankedBrandTokens: List<String>,
        maxBrandCount: Int,
    ): List<String> {
        val curated = curatedBrandTokens.take(maxBrandCount)
        if (curated.size >= maxBrandCount) {
            return curated
        }
        val remaining = maxBrandCount - curated.size
        val curatedSet = curated.toHashSet()
        val rankedFill = rankedBrandTokens
            .asSequence()
            .filterNot { it in curatedSet }
            .take(remaining)
            .toList()
        return curated + rankedFill
    }

    companion object {
        const val BRAND_FETCH_COUNT = 50
    }
}
