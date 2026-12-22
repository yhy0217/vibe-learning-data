package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutSetting.MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_PDP_261215
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Type.PRODUCT_PAGE_HEADER_CAROUSEL
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RELATED_PRODUCTS_MIN_TILES = 1

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
class LoggedOutProductPageRelatedProductsSduiRecommender @Inject internal constructor(
    private val settings: Settings,
    private val relatedProductsRecommendationService: LoggedOutProductPageRelatedProductsRecommendationService,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<LoggedOutProductPageRelatedProductsSduiData>() {

    override val config = RecommenderConfig(minTileOverride = RELATED_PRODUCTS_MIN_TILES)

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (!settings.get(context.sessionData, MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022)) {
                return@produced null
            }

            val carousel = relatedProductsRecommendationService.resolveCarousel(context)
                ?: return@produced null

            LoggedOutProductPageRelatedProductsSduiData(
                mainText = carousel.mainText,
                onClickEventName = carousel.onClickEventName,
                recoveryKeys = carousel.rpcProducts
                    .filter { it.token != null }
                    .map { rpcProduct ->
                        ProductForEnrichment.fromProto(
                            rpcProduct,
                            postSlottingCandidateSetId = carousel.postSlottingCandidateSetId,
                        )
                    },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: LoggedOutProductPageRelatedProductsSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName
        val title = data.mainText

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = title,
                        placement = ABOVE_TITLE,
                        type = PRODUCT_PAGE_HEADER_CAROUSEL,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }

        val isMobileApp = context.platform == LayoutElement.Platform.APP
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            carouselStyle = ProductPageCarouselStyleResolver.carouselStyle(isMobileApp, showXLargeTile = false),
            componentContainerStyle = ProductPageCarouselStyleResolver.componentContainerStyle(isMobileApp),
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getLoggedOutRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_PDP_261215,
                ),
            ),
        )
    }
}

data class LoggedOutProductPageRelatedProductsSduiData(
    override val recommenderClassName: String? = null,
    val mainText: String,
    override val onClickEventName: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_PAGE_HEADER_CAROUSEL
    override val placement: LayoutElement.Placement? = ABOVE_TITLE
    override val showVerticalImagery: Boolean? = null
}
