package com.faire.layout.category_page.global_layout_recommenders

import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LayoutElementImageFanTile
import com.faire.seo.SeoKeywordService
import com.faire.seo.SeoUrlUtilities
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.CategoryNameConfiguration
import com.faire.seo.category_meta_tags.sentenceCaseWhenNotGerman
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LOGGED_OUT_RETAILERS)

// "More in C3" always surfaces C3-level suggestions scoped under a C1 category, so this
// widget only renders on C1 category pages — it does not generalize to C2/C3/C4+ pages.
private const val C1_TREE_LEVEL = 1

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageMoreInC3TilesRecommender @Inject internal constructor(
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val seoKeywordService: SeoKeywordService,
    private val seoUrlUtilities: SeoUrlUtilities,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                displayPage = LayoutElement.DisplayPage.LOGGED_OUT_CATEGORY_PAGE,
                type = LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_MORE_IN_C3_TILES,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null, // Component doesn't hold product or brand tiles
                ),
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>()
        if (request == null) return null
        val pathIdentifier = request.pathIdentifier
        if (pathIdentifier == null) return null

        val generalCategory = context.categoryTree.findGeneralCategoryByPathIdentifier(pathIdentifier)
        if (generalCategory == null) return null
        // Only renders on C1 category pages — see C1_TREE_LEVEL doc comment above.
        if (generalCategory.treeLevel != C1_TREE_LEVEL) {
            return null
        }

        val moreInC3 = seoKeywordService.getMoreInC3WithImagesForCategory(pathIdentifier)
        if (moreInC3 == null) {
            logger.warn(
                "MoreInC3Tiles: removed — getMoreInC3WithImagesForCategory returned null",
                mapOf("pathIdentifier" to pathIdentifier),
            )
            return null
        }
        val moreInC3Tiles = moreInC3.moreInC3Pills.filter { it.image != null }
        if (moreInC3Tiles.isEmpty()) {
            logger.warn(
                "MoreInC3Tiles: removed — no pills with images",
                mapOf(
                    "pathIdentifier" to pathIdentifier,
                    "totalPills" to moreInC3.moreInC3Pills.size.toString(),
                    "pillsWithImages" to "0",
                ),
            )
            return null
        }

        val layoutElementData = moreInC3Tiles.mapNotNull { tile ->
            val discoverQuery = tile.name ?: return@mapNotNull null
            val seoFriendlyQuery = seoUrlUtilities.toSeoFriendlyQuery(discoverQuery)
            val ctaLink = urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .discoverPage(seoFriendlyQuery)
                .getRelative()

            LayoutElementData(
                imageFanTile = LayoutElementImageFanTile(
                    ctaLink = ctaLink,
                    images = listOfNotNull(tile.image),
                    searchTile = LayoutElementImageFanTile.SearchTile(
                        query = discoverQuery.sentenceCaseWhenNotGerman(stringTranslator.getLocaleKey()),
                    ),
                ),
            )
        }

        if (layoutElementData.isEmpty()) {
            logger.warn(
                "MoreInC3Tiles: removed — layoutElementData empty after mapping",
                mapOf("pathIdentifier" to pathIdentifier, "tilesWithImages" to moreInC3Tiles.size.toString()),
            )
            return null
        }
        val categoryName = categoryMetaTagsFetcher.getCategoryName(
            pathIdentifier = pathIdentifier,
            categoryNameConfig = CategoryNameConfiguration.STANDARD_OVERRIDE,
            navigationTree = context.navigationTree,
        )
        return layoutElement.copy(
            categoryPageIdentifier = pathIdentifier,
            mainText = stringTranslator.get(
                "layout.category_page.logged_out.more_in_c3_tiles.main_text",
                categoryName,
            ),
            layoutElementData = layoutElementData,
        )
    }
}
