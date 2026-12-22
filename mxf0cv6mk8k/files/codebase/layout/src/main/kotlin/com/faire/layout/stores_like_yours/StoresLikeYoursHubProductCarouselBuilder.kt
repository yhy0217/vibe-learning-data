@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.homepage.SeeMoreLayoutRecommenderUtils
import com.faire.layout.isMobileClient
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.PslySeeMoreCtaBuilder
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.data.Tile
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class StoresLikeYoursHubProductCarouselData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val onClickEventName: String,
    val storeType: String?,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}

/**
 * Shared by the Hub's product carousels, which differ only in their copy, component name and see-more page. A carousel
 * links to its see-more page with a "Shop all" button, unless the page would not have enough products to open.
 */
@Singleton
internal class StoresLikeYoursHubProductCarouselBuilder @Inject constructor(
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val stringTranslator: StringTranslator,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val seeMoreCtaBuilder: PslySeeMoreCtaBuilder,
    private val seeMoreLayoutRecommenderUtils: SeeMoreLayoutRecommenderUtils,
) {
    fun build(
        context: LayoutCompilerContext,
        data: StoresLikeYoursHubProductCarouselData,
        batch: TileBatch,
        titleKey: String,
        subtitleKey: String,
        seeMoreRecommenderType: SeeMoreRecommenderType,
    ): List<Component> {
        val title = stringTranslator.get(titleKey)
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            subtitle = data.storeType?.let { stringTranslator.get(subtitleKey, mapOf("storeType" to it)) },
            variant = Tile.ProductTileVariant.CONDENSED,
            componentName = data.onClickEventName,
            componentContainerData = null,
            ctaButton = buildShopAllButton(context, data, title, seeMoreRecommenderType),
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
                ),
            ),
        )
    }

    private fun buildShopAllButton(
        context: LayoutCompilerContext,
        data: StoresLikeYoursHubProductCarouselData,
        title: String,
        seeMoreRecommenderType: SeeMoreRecommenderType,
    ): SDUIButton? {
        if (!seeMoreLayoutRecommenderUtils.hasEnoughForSeeMorePage(data.recoveryKeys.size)) return null
        val cta = seeMoreCtaBuilder.build(
            title = title,
            isMobileApp = context.platform == LayoutElement.Platform.APP,
            seeMoreRecommenderType = seeMoreRecommenderType,
        )
        return seeMoreCtaBuilder.buildButton(
            cta = cta,
            isMobile = context.requestInformation.isMobileClient,
        )
    }

    companion object {
        internal const val MIN_PRODUCTS = 6
        internal const val MAX_PRODUCTS = 12
        internal const val CANDIDATE_MULTIPLIER = 3
        internal const val MAX_CANDIDATE_PRODUCTS = MAX_PRODUCTS * CANDIDATE_MULTIPLIER

        val CONFIG = RecommenderConfig(
            minTileOverride = MIN_PRODUCTS,
            maxTileOverride = MAX_PRODUCTS,
        )
    }
}
