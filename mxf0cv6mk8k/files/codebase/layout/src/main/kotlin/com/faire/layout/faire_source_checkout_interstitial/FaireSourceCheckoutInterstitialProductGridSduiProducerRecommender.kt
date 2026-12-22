package com.faire.layout.faire_source_checkout_interstitial

import com.faire.common.TokenType.BRAND
import com.faire.common.toTokenOrNull
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.events.ComponentContainerData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS
import com.faire.layout.OnClickEventNames.CHECKOUT_INTERSTITIAL_FAIRE_SOURCE_PRODUCT_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.recommendations.FaireSourceCheckoutInterstitialRecommendationService
import com.faire.layout.recommendations.sdui.GridFillCalculator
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
import com.faire.proto.data.Component
import com.faire.proto.data.GetFaireSourceCheckoutInterstitialRequest
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FAIRE_SOURCE)

/**
 * Emits the Faire Source checkout interstitial product grid as an SDUI [Component] directly
 * without going through the [com.faire.proto.data.LayoutElement] intermediate.
 *
 * Shares all data fetching via [FaireSourceCheckoutInterstitialRecommendationService.resolveGrid].
 */
@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender @Inject constructor(
    private val faireSourceCheckoutInterstitialRecommendationService: FaireSourceCheckoutInterstitialRecommendationService,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val renderableProductTileAdaptor: LoggedInRenderableProductTileAdaptor,
    private val settings: Settings,
) : ComponentProducerRecommender<FaireSourceCheckoutInterstitialProductGridUpdatedData>() {

    override val config = RecommenderConfig(
        minTileOverride = NUM_GRID_COLUMNS,
        maxTileOverride = MAX_GRID_TILES,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val requestId = context.requestId ?: return@produced null

            val checkoutBrandToken = context.typedRequest<GetFaireSourceCheckoutInterstitialRequest>()
                ?.checkoutBrandToken
                ?.toTokenOrNull<BRAND>()

            val grid = faireSourceCheckoutInterstitialRecommendationService.resolveGrid(
                retailerToken = retailerToken,
                requestId = requestId,
                checkoutBrandToken = checkoutBrandToken,
                productContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition(
                        "${context.requestInformation.platformId}$CHECKOUT_INTERSTITIAL_FAIRE_SOURCE_PRODUCT_GRID",
                    )
                    ?.productContainerDefinition,
            ) ?: return@produced null

            FaireSourceCheckoutInterstitialProductGridUpdatedData(
                onClickEventName = grid.onClickEventName,
                recoveryKeys = grid.rpcProducts.map { ProductForEnrichment.fromProto(it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: FaireSourceCheckoutInterstitialProductGridUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val componentContainerData = ComponentContainerData.forProduct(
            productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_PRODUCT_GRID,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )

        val effectiveKeys = context.getEffectiveRecoveryKeys(data)
        val resolvedTiles = batch.recoverProductTiles(effectiveKeys)
        val resolvedKeys = effectiveKeys.filter { resolvedTiles.containsKey(it) }
        val surfacedCount = GridFillCalculator.completeRowCount(
            availableProductCount = resolvedKeys.size,
            columns = NUM_GRID_COLUMNS,
            maxRows = NUM_GRID_ROWS,
        )
        logUnderfill(
            retailerToken = context.retailerTokenOptional?.id,
            requestedTiles = effectiveKeys.size,
            resolvedTiles = resolvedKeys.size,
            surfacedTiles = surfacedCount,
        )
        if (surfacedCount == 0) return listOf()

        val surfacedKeys = resolvedKeys.take(surfacedCount)
        val renderData = data.copy(recoveryKeys = surfacedKeys)
        context.setModifiedRecoveryKeys(renderData, surfacedKeys)

        return productGridBuilder.buildStandardProductGrid(
            context = context,
            data = renderData,
            batch = batch,
            title = null,
            componentName = componentName,
            componentContainerData = componentContainerData,
            variant = ProductTileVariant.CONDENSED,
            columnLayoutOverride = GRID_COLUMN_LAYOUT,
            columnSpacingOverride = GRID_COLUMN_SPACING,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableProductTileAdaptor,
                enableQuickViewCta = true,
                showFindSimilarCta = false,
                includeMediaSwatches = false,
                includeProgramLabels = false,
                includeFavourite = false,
            ),
        )
    }

    private fun logUnderfill(retailerToken: String?, requestedTiles: Int, resolvedTiles: Int, surfacedTiles: Int) {
        val maxRecommendations = settings.get(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS).toInt()
        if (resolvedTiles >= maxRecommendations) return
        logger.warn(
            "Faire Source checkout interstitial resolved fewer tiles than the grid holds",
            metadata = buildMap {
                retailerToken?.let { put("retailerToken", it) }
                put("expectedTiles", maxRecommendations)
                put("requestedTiles", requestedTiles)
                put("resolvedTiles", resolvedTiles)
                put("surfacedTiles", surfacedTiles)
            },
        )
    }

    companion object {
        const val NUM_GRID_COLUMNS = 4
        const val NUM_GRID_ROWS = 2
        const val MAX_GRID_TILES = NUM_GRID_COLUMNS * NUM_GRID_ROWS
        const val MOBILE_NUM_GRID_COLUMNS = 2
        val GRID_COLUMN_SPACING = Spacing.S

        val GRID_COLUMN_LAYOUT = SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
            responsiveNumColumns = ResponsiveInt(
                mobileAndAbove = MOBILE_NUM_GRID_COLUMNS,
                tabletAndAbove = NUM_GRID_COLUMNS,
                desktopAndAbove = NUM_GRID_COLUMNS,
                xLargeAndAbove = NUM_GRID_COLUMNS,
            ),
        )
    }
}

data class FaireSourceCheckoutInterstitialProductGridUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_GRID
    override val showVerticalImagery: Boolean? = null
}
