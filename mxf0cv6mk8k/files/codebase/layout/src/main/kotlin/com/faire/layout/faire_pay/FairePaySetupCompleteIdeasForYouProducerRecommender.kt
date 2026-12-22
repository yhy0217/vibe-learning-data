package com.faire.layout.faire_pay

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames.FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_PRODUCTS_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductGridBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.GridComponent
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.search.SearchRecommendedProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_IDEAS_FOR_YOU_TILES = 10
private const val MAX_ROWS = 2
private const val MOBILE_MAX_ROWS = 4
private const val MOBILE_AND_ABOVE_COLUMNS = 2
private const val TABLET_AND_ABOVE_COLUMNS = 4
private const val DESKTOP_AND_ABOVE_COLUMNS = 5

@Singleton
@TagProductArea(ProductArea.FAIRE_PAY)
internal class FairePaySetupCompleteIdeasForYouProducerRecommender @Inject constructor(
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val stringTranslator: StringTranslator,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<FairePaySetupCompleteIdeasForYouData>() {

    override val config = RecommenderConfig(
        minTileOverride = 1,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val requestContext = context.resolveFairePaySetupCompleteRequestContext() ?: return@produced null

            val response = searchRecommendedProductsClient.getHomeFeedRecommendationsForFairePaySetupComplete(
                retailerToken = requestContext.retailerToken.id,
                requestId = requestContext.requestId,
                maxNumResults = MAX_IDEAS_FOR_YOU_TILES,
                productContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition(FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_PRODUCTS_GRID)
                    ?.productContainerDefinition,
            )
            if (response.rpcProducts.isEmpty()) return@produced null

            FairePaySetupCompleteIdeasForYouData(recoveryKeys = response.rpcProducts.map { ProductForEnrichment.fromProto(it) })
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: FairePaySetupCompleteIdeasForYouData,
        batch: TileBatch,
    ): List<Component> {
        return productGridBuilder.buildStandardProductGrid(
            context = context,
            data = data,
            batch = batch,
            title = stringTranslator.get("layout.ideas_for_you.title"),
            componentName = FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_PRODUCTS_GRID,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_PRODUCTS_GRID),
            // The carousel component in Complete Your Cart has mobile horizontal padding built into the
            // FE client, outside of SDUI. Since the page template adds no horizontal padding of its own,
            // this grid needs matching mobile-only padding here so the two sections stay aligned on mweb.
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    responsiveHorizontalSpacing = ResponsiveSpacing(
                        mobileAndAbove = Spacing.R,
                        tabletAndAbove = Spacing.SPACING_NONE,
                    ),
                ),
            ),
            columnLayoutOverride = SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
                responsiveNumColumns = ResponsiveInt(
                    mobileAndAbove = MOBILE_AND_ABOVE_COLUMNS,
                    tabletAndAbove = TABLET_AND_ABOVE_COLUMNS,
                    desktopAndAbove = DESKTOP_AND_ABOVE_COLUMNS,
                ),
            ),
            // desktopAndAbove has no field on ResponsiveTruncationBehaviour (only
            // mobile/tablet are overridden below), so this flat value is both the desktop
            // behaviour and the fallback for any other viewport.
            truncationBehaviour = clipTruncation(MAX_ROWS),
            responsiveTruncationBehaviour = GridComponent.ResponsiveTruncationBehaviour(
                mobileAndAbove = clipTruncation(MOBILE_MAX_ROWS),
                tabletAndAbove = clipTruncation(MAX_ROWS),
            ),
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
                ),
            ),
        )
    }

    private fun clipTruncation(maxRows: Int): GridComponent.TruncationBehaviour =
        GridComponent.TruncationBehaviour(clip = GridComponent.ClippedTruncationBehaviour(maxRows = maxRows))
}

internal data class FairePaySetupCompleteIdeasForYouData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val onClickEventName: String = FAIRE_PAY_SETUP_COMPLETE_IDEAS_FOR_YOU_PRODUCTS_GRID
    override val type: ComponentType = ComponentType.PRODUCT_TILE_GRID
    override val showVerticalImagery: Boolean? = null
}
