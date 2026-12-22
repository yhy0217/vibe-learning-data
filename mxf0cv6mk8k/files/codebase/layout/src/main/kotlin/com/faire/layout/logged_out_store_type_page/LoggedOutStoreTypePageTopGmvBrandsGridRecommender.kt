package com.faire.layout.logged_out_store_type_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutPriorities
import com.faire.layout.OnClickEventNames
import com.faire.layout.logged_out.category_page.top_brands.LoggedOutTopGmvBrandsGridLayoutElementPopulator
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.logging.BrandContainerDefinition
import com.faire.proto.logging.BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.BrandSurfaceContainer.LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID
import com.faire.taxonomy.GoogleStoreTypeTopC1Resolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SURFACE = "store_type_page"

/**
 * Logged-out store type page: top GMV brands grid keyed by the highest-ranked C1 mapped to the page's
 * Google store type that exists on the page's navigation tree, resolved via
 * [GoogleStoreTypeTopC1Resolver.findTopC1Category]. Store types with no mapped C1 on the tree get no grid.
 *
 * Once the C1 is resolved, downstream populating
 * (navigation-tree validation, top-brands lookup, token selection, main-text) is delegated
 * to [LoggedOutTopGmvBrandsGridLayoutElementPopulator] so we share the pipeline with the
 * monolith's `LoggedOutCategoryPageTopGmvBrandsGridRecommender`. This surface is intentionally
 * not gated on the C1/C2 rerouting experiment flag — see that recommender's KDoc for context.
 *
 * `shuffleTokens` is disabled because the populator returns brand tokens in a deliberate
 * `curated + rankedFill` order (asserted by the populator's unit test). The sibling category-page
 * recommender escapes the `LayoutElementRecommender.maybeShuffleTokensInLayoutElement` shuffle
 * only via the `CATEGORY_PAGE` displayPage exemption; we have to opt out explicitly here.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePageTopGmvBrandsGridRecommender @Inject constructor(
    private val googleStoreTypeTopC1Resolver: GoogleStoreTypeTopC1Resolver,
    private val populator: LoggedOutTopGmvBrandsGridLayoutElementPopulator,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = false)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.BRAND_TILE_GRID,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                displayPage = LayoutElement.DisplayPage.LOGGED_OUT_STORE_TYPE_PAGE,
                onClickEventName = OnClickEventNames.LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID,
                // The logged-out store-type page is a slug-routed SEO/marketing surface; pin to
                // WEB to match the sibling LoggedOutStoreTypePageSubcategoryCarouselRecommender.
                // Mobile clients are not a target for this surface today.
                platform = LayoutElement.Platform.WEB,
                priority = LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = ComponentContainerDefinition(
                        brandContainerDefinition = BrandContainerDefinition(
                            brandSurfaceContainer = LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID,
                            brandContainerVariant = BRAND_CONTAINER_VARIANT_EMPTY,
                        ),
                    ),
                ),
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val storeType = context.loggedOutGoogleStoreType ?: return null
        val topC1UrlId = googleStoreTypeTopC1Resolver.findTopC1Category(storeType, context.navigationTree)
            ?.urlId
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return populator.populate(layoutElement, topC1UrlId, context, surface = SURFACE)
    }
}
