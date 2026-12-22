package com.faire.layout.logged_out_store_type_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutPriorities
import com.faire.layout.recommendations.LoggedOutPopularByStoreTypeRecommendationService
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.TOP
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MIN_TILES = 6

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePagePopularProductsLayoutElementRecommender @Inject constructor(
    private val loggedOutPopularByStoreTypeRecommendationService:
    LoggedOutPopularByStoreTypeRecommendationService,
) : GlobalLayoutRecommender() {

    override val config = RecommenderConfig(
        shuffleTokens = true,
        minTileOverride = MIN_TILES,
        maxTileOverride = MAX_TILES,
    )

    companion object {
        const val MAX_TILES = 12
    }

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = PRODUCT_TILE_CAROUSEL,
                placement = TOP,
                priority = LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val storeType = context.loggedOutGoogleStoreType ?: return null
        val geo = context.loggedOutNuxGeo ?: return null
        return loggedOutPopularByStoreTypeRecommendationService.getCarousel(
            googleStoreType = storeType,
            geo = geo,
            baseLayoutElement = layoutElement,
        )
    }
}
