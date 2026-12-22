package com.faire.layout.faire_source_atc_mini_shop

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.events.ComponentContainerData
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.FaireSourceAtcMiniShopRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderProductGridBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.GetFaireSourceAtcMiniShopRequest
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FAIRE_SOURCE)

/**
 * Emits the Faire Source ATC mini shop product grid as an SDUI [Component] directly without
 * going through the [com.faire.proto.data.LayoutElement] intermediate.
 *
 * Shares all data fetching via [FaireSourceAtcMiniShopRecommendationService.resolveGrid].
 */
@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceAtcMiniShopProductGridSduiProducerRecommender @Inject constructor(
    private val faireSourceAtcMiniShopRecommendationService: FaireSourceAtcMiniShopRecommendationService,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val settings: Settings,
) : ComponentProducerRecommender<FaireSourceAtcMiniShopProductGridUpdatedData>() {

    override val config = RecommenderConfig(
        minTileOverride = 1,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val request = context.typedRequest<GetFaireSourceAtcMiniShopRequest>() ?: return@produced null
            val retailerToken = context.retailerTokenOptional ?: return@produced null

            val grid = faireSourceAtcMiniShopRecommendationService.resolveGrid(
                request = request,
                retailerToken = retailerToken,
                requestId = context.requestId ?: "",
            ) ?: return@produced null

            FaireSourceAtcMiniShopProductGridUpdatedData(
                onClickEventName = grid.onClickEventName,
                recoveryKeys = grid.rpcProducts.map { ProductForEnrichment.fromProto(it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: FaireSourceAtcMiniShopProductGridUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val componentContainerData = ComponentContainerData.forProduct(
            productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )

        val components = productGridBuilder.buildStandardProductGrid(
            context = context,
            data = data,
            batch = batch,
            title = null,
            componentName = componentName,
            componentContainerData = componentContainerData,
            columnLayoutOverride = SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
                responsiveNumColumns = ResponsiveInt(
                    mobileAndAbove = 2,
                    tabletAndAbove = 4,
                    desktopAndAbove = 4,
                    xLargeAndAbove = 4,
                ),
            ),
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor(context),
                showFindSimilarCta = false,
            ),
            isProductListingSurface = true,
        )
        if (components.isEmpty()) {
            return components
        }

        val maxRecommendations = settings.get(FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS).toInt()
        return components.map { component ->
            logUnexpectedTileCount(component, maxRecommendations)
        }
    }

    private fun renderableTileAdaptor(context: LayoutCompilerContext): RenderableProductTileAdaptor? =
        renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
        )

    private fun logUnexpectedTileCount(
        component: Component,
        maxRecommendations: Int,
    ): Component {
        val gridComponent = component.gridComponent ?: return component
        val finalTileCount = gridComponent.tiles.size
        if (finalTileCount < maxRecommendations) {
            logger.warn(
                "Faire Source ATC mini shop has fewer tiles than expected after enrichment",
                metadata = mapOf(
                    "expectedTiles" to maxRecommendations,
                    "actualTiles" to finalTileCount,
                ),
            )
        }
        return component
    }
}

data class FaireSourceAtcMiniShopProductGridUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_GRID
    override val showVerticalImagery: Boolean? = null
}
