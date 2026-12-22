package com.faire.layout.recommendations.sdui

import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames.THEMATIC_IDEA_PAGE_PRODUCT_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ThematicIdeaPageLayoutRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_PRODUCTS_IN_GRID = 60

/**
 * Thematic-idea detail page product grid: shows the products in the idea currently being viewed, up to
 * [MAX_PRODUCTS_IN_GRID].
 */
@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
class ThematicIdeaProductGridSduiProducerRecommender @Inject internal constructor(
    private val thematicIdeasSduiRecommendationService: ThematicIdeasSduiRecommendationService,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<ThematicIdeaProductGridSduiData>() {

    override val config = RecommenderConfig(
        maxTileOverride = MAX_PRODUCTS_IN_GRID,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val request = context.request as? ThematicIdeaPageLayoutRequest ?: return@produced null
            val ideaToken = request.ideaToken?.toTokenOrNull<THEMATIC_IDEA>() ?: return@produced null

            val idea = thematicIdeasSduiRecommendationService.getThematicIdea(retailerToken, ideaToken)
                ?: return@produced null
            if (idea.productTokens.isEmpty()) return@produced null

            ThematicIdeaProductGridSduiData(
                onClickEventName = THEMATIC_IDEA_PAGE_PRODUCT_GRID,
                recoveryKeys = idea.productTokens.map { ProductForEnrichment(token = it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ThematicIdeaProductGridSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val isMobileApp = context.platform == LayoutElement.Platform.APP

        return productGridBuilder.buildStandardProductGrid(
            context = context,
            data = data,
            batch = batch,
            title = null,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter.getProductComponentContainerData(
                componentName,
            ),
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = ThematicIdeaPageContainerStyleResolver.productGridVerticalSpacing(isMobileApp),
                horizontalSpacing = ThematicIdeaPageContainerStyleResolver.horizontalSpacing(isMobileApp),
                contentWidth = ThematicIdeaPageContainerStyleResolver.contentWidth(isMobileApp),
            ),
            columnSpacingOverride = ThematicIdeaPageContainerStyleResolver.productGridColumnSpacing,
            rowSpacingOverride = ThematicIdeaPageContainerStyleResolver.productGridRowSpacing,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor(context),
            ),
        )
    }

    private fun renderableTileAdaptor(context: LayoutCompilerContext): RenderableProductTileAdaptor? =
        renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
        )
}

data class ThematicIdeaProductGridSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment> = listOf(),
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = null
    override val showVerticalImagery: Boolean? = null
}
