package com.faire.layout.pages.cart

import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE
import com.faire.layout.ProductsYouMayLikeHelper
import com.faire.layout.pages.cart.CartRecommendationConstants.MIN_ELEMENTS_PER_CAROUSEL
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.EMPTY_CART
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.retailers.pre_signup_activities.RetailerPreSignupActivityFetcher
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
class EmptyCartProductsYouMayLikeRecommender @Inject internal constructor(
    private val productsYouMayLikeHelper: ProductsYouMayLikeHelper,
    private val retailerPreSignupActivityFetcher: RetailerPreSignupActivityFetcher,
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
                displayPage = EMPTY_CART,
            ),
        )
    }

    @Trace
    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val retailer = context.retailer ?: return null
        val retailerPreSignUpActivity = retailerPreSignupActivityFetcher.getRetailerPreSignUpActivity(
            retailerToken = context.retailerToken,
            retailerCreatedAt = retailer.createdAtMillis?.toDateTime(),
        )
        val productsYouMayLikeElement = productsYouMayLikeHelper.getProductsYouMayLikeElements(
            retailerToken = context.retailerToken,
            retailer = retailer,
            retailerPreSignUpActivity = retailerPreSignUpActivity,
        ) ?: return null

        return productsYouMayLikeElement.copy(
            onClickEventName = CART_PAGE_PRODUCTS_YOU_MAY_LIKE,
            displayPage = EMPTY_CART,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = ProductSurfaceContainer.CART_PRODUCTS_YOU_MAY_LIKE,
                        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            ),
        )
    }
}
