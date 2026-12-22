package com.faire.layout.logged_out.category_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout.category_page.constants.RetailerCategoryPageLayoutConstants.RETAILER_CATEGORY_PAGE_IDENTIFIERS
import com.faire.layout.logged_out.category_page.top_brands.LoggedOutTopGmvBrandsGridLayoutElementPopulator
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.logging.BrandContainerDefinition
import com.faire.proto.logging.BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.BrandSurfaceContainer.LOGGED_OUT_CATEGORY_PRODUCT_RESULTS_TOP_GMV_BRANDS_GRID
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SURFACE = "category_page"

/**
 * Recommender for logged-out category page top GMV brands as a brand grid.
 *
 * Resolves the path identifier from the category-page request and validates it is a known
 * retailer-page or generally-second-level category, then delegates the shared downstream pipeline
 * (navigation-tree validation, canonical conversion, top-brands lookup, token selection,
 * main-text) to [LoggedOutTopGmvBrandsGridLayoutElementPopulator] — the same populator used by
 * `LoggedOutStoreTypePageTopGmvBrandsGridRecommender` in the layout service.
 *
 * The populator's main-text key (`layout.category_page.logged_out.top_gmv_brands_grid.main_text`)
 * lives in `layout-migrating` (`layout_migrating/strings_*.properties`), registered at runtime via
 * [com.faire.layout.migrating.LayoutMigratingStringsBundleProvider]. `backend-layout` declares
 * `implementation(project(":layout:layout-migrating"))`, so the monolith classpath includes both
 * the populator and its string bundle during the layout service-extraction transition.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageTopGmvBrandsGridRecommender @Inject internal constructor(
    private val populator: LoggedOutTopGmvBrandsGridLayoutElementPopulator,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.BRAND_TILE_GRID,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_TOP_GMV_BRANDS_GRID,
                platform = LayoutElement.Platform.WEB,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = ComponentContainerDefinition(
                        brandContainerDefinition = BrandContainerDefinition(
                            brandSurfaceContainer = LOGGED_OUT_CATEGORY_PRODUCT_RESULTS_TOP_GMV_BRANDS_GRID,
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
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null
        val pathIdentifier = request.pathIdentifier ?: context.secondaryIdentifier ?: return null

        val isValidCategory = pathIdentifier in RETAILER_CATEGORY_PAGE_IDENTIFIERS ||
            pathIdentifier in context.categoryTree.generalSecondLevelPathIdentifiers()
        if (!isValidCategory) return null

        return populator.populate(layoutElement, pathIdentifier, context, surface = SURFACE)
    }
}
