package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSetting.MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Type.PRODUCT_PAGE_HEADER_CAROUSEL
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
class LoggedOutProductPageRelatedProductsRecommender @Inject internal constructor(
    private val settings: Settings,
    private val relatedProductsRecommendationService: LoggedOutProductPageRelatedProductsRecommendationService,
) : ProductPageLayoutElementRecommender() {
    override val config = super.config.copy(shuffleTokens = true)

    override fun getUnpopulatedElement(): LayoutElement {
        return LayoutElement(
            type = PRODUCT_PAGE_HEADER_CAROUSEL,
            placement = ABOVE_TITLE,
        )
    }

    override fun updateOrRemoveElementUnsafe(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        if (settings.get(context.sessionData, MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022)) return null

        val carousel = relatedProductsRecommendationService.resolveCarousel(context)
            ?: return null

        return layoutElement.copy(
            type = PRODUCT_PAGE_HEADER_CAROUSEL,
            placement = ABOVE_TITLE,
            mainText = carousel.mainText,
            onClickEventName = carousel.onClickEventName,
            tokens = carousel.productTokens,
            rpcProducts = carousel.rpcProducts,
        )
    }
}
