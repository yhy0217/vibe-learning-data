package com.faire.layout.product_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames.INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.retailers.insider.HighlightMaooDiscountsExperimentResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MIN_INSIDER_DISCOUNT_CAROUSEL_PRODUCTS = 5

@Singleton
@TagProductArea(ProductArea.INSIDER)
internal class ProductPageInsiderDiscountSduiProducerRecommender @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val insiderDiscountCarouselGate: ProductPageInsiderDiscountCarouselGate,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val carouselTileParityResolver: ProductPageCarouselTileParityResolver,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<ProductPageInsiderDiscountSduiUpdatedData>() {

    override val config = RecommenderConfig(
        minTileOverride = MIN_INSIDER_DISCOUNT_CAROUSEL_PRODUCTS,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val gateResult = insiderDiscountCarouselGate.evaluate(context) ?: return@produced null

            val platformId = requestInformationProvider.getIfInScope()?.platformId ?: "web"
            ProductPageInsiderDiscountSduiUpdatedData(
                recommenderClassName = getRecommenderClassName(),
                onClickEventName = "${platformId}_$INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX",
                recoveryKeys = gateResult.products.recoveryKeys.map { ProductForEnrichment.fromProto(it) },
                showVerticalImagery = gateResult.products.showVerticalImagery,
                type = if (gateResult.carouselTakesSlot) {
                    ComponentType.PRODUCT_TILE_CAROUSEL
                } else {
                    ComponentType.NO_OP_LAYOUT_ELEMENT
                },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageInsiderDiscountSduiUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val assignExperimentOnView = assignHighlightMaooDiscountsExperimentOnView(context)
        val isAssignmentCarrier = data.type == ComponentType.NO_OP_LAYOUT_ELEMENT
        val showXLargeTile = !isAssignmentCarrier && carouselTileParityResolver.showXLargeTile(context)
        val carousel = productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = stringTranslator.get(CAROUSEL_TITLE_STRING_KEY),
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            carouselStyle = ProductPageCarouselStyleResolver.carouselStyle(isMobileApp, showXLargeTile),
            componentContainerStyle = ProductPageCarouselStyleResolver.componentContainerStyle(isMobileApp),
            onView = assignExperimentOnView,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor(context),
            ),
        )
        if (carousel.isEmpty()) return listOf()

        return if (isAssignmentCarrier) {
            listOf(buildAssignmentCarrier(context, componentName, assignExperimentOnView))
        } else {
            carousel
        }
    }

    private fun renderableTileAdaptor(context: LayoutCompilerContext): RenderableProductTileAdaptor? =
        renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
        )

    private fun assignHighlightMaooDiscountsExperimentOnView(context: LayoutCompilerContext): List<Action> {
        return listOf(
            Action(
                assignSetting = AssignSettingAction(
                    settingName = HighlightMaooDiscountsExperimentResolver.highlightMaooDiscountsExperiment(
                        context.retailer?.latestMembershipState,
                    ).name,
                ),
            ),
        )
    }

    private fun buildAssignmentCarrier(
        context: LayoutCompilerContext,
        componentName: String,
        assignExperimentOnView: List<Action>,
    ): Component {
        return SDUISpacerComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
                componentContainerData = ComponentContainerDefinitionConverter
                    .getProductComponentContainerData(componentName),
            ),
            onView = assignExperimentOnView,
        )
    }

    companion object {
        const val CAROUSEL_TITLE_STRING_KEY = "layout.api.insider_discount_carousel.title"
    }
}

internal data class ProductPageInsiderDiscountSduiUpdatedData(
    override val recommenderClassName: String?,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val showVerticalImagery: Boolean?,
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
}
