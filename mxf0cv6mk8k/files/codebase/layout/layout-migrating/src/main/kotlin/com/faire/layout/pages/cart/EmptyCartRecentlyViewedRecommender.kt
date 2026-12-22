package com.faire.layout.pages.cart

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.CART_PAGE_RECENTLY_VISITED_PRODUCTS
import com.faire.layout.pages.cart.CartRecommendationConstants.MIN_ELEMENTS_PER_CAROUSEL
import com.faire.layout.pages.cart.CartRecommendationConstants.PAGE_SIZE_TO_FETCH
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.product.ProductRecommendationHelper
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.EMPTY_CART
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
class EmptyCartRecentlyViewedRecommender @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
    private val productRecommendationHelper: ProductRecommendationHelper,
) : GlobalLayoutRecommender() {

    // Preserve the legacy EmptyCartPageRecommendationProvider behavior: show the carousel as long as
    // there is at least one tile. Without this, the framework falls back to LAYOUT_ELEMENT_DATA_MIN_LIMIT = 5.
    override val config = RecommenderConfig(
        minTileOverride = MIN_ELEMENTS_PER_CAROUSEL,
        shuffleTokens = false,
    )

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = PRODUCT_TILE_CAROUSEL,
                onClickEventName = CART_PAGE_RECENTLY_VISITED_PRODUCTS,
                displayPage = EMPTY_CART,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = ComponentContainerDefinition(
                        productContainerDefinition = ProductContainerDefinition(
                            productSurfaceContainer = ProductSurfaceContainer.CART_RECENTLY_VISITED_PRODUCTS,
                            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                        ),
                    ),
                ),
            ),
        )
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        if (context.sessionData.isLoggedOut) return null
        val recentlyViewed = productRecommendationHelper.getRecentlyViewedProductsAndBrands(
            retailerToken = context.retailerToken,
            excludedProduct = null,
            numResults = PAGE_SIZE_TO_FETCH,
            sourceName = javaClass.simpleName,
        )

        if (recentlyViewed.products.size < MIN_ELEMENTS_PER_CAROUSEL) return null

        return layoutElement.copy(
            mainText = layoutElementTranslator.get("layout.recently_viewed.title"),
            displayPage = EMPTY_CART,
            tokens = recentlyViewed.products.mapNotNull { it.token },
        )
    }
}
