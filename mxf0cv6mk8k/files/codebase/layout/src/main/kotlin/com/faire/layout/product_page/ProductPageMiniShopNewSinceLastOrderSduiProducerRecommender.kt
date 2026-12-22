package com.faire.layout.product_page

import com.faire.common.DateTimes
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.events.ComponentContainerData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL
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
import com.faire.layout_compiler.TileBatch
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val TITLE_KEY = "layout.mini_brand_shop.new_since_last_order_carousel.dated_main_text"
private val PRODUCT_SURFACE_CONTAINER = ProductSurfaceContainer.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL
private val PRODUCT_CONTAINER_VARIANT = ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_NEW_SINCE_LAST_ORDER
private val CONTAINER = ProductContainerDefinition(
    productSurfaceContainer = PRODUCT_SURFACE_CONTAINER,
    productContainerVariant = PRODUCT_CONTAINER_VARIANT,
)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageMiniShopNewSinceLastOrderSduiProducerRecommender @Inject constructor(
    private val fetcher: MiniShopNewSinceLastOrderFetcher,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val layoutPlanProvider: MiniShopLayoutPlanProvider,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val stringTranslator: StringTranslator,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val dateFormatter: DateFormatter,
    private val clock: Clock,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : ComponentProducerRecommender<ProductPageMiniShopNewSinceLastOrderSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = MiniShopProductAllocator.VISIBLE_ROW_SIZE,
        badgeRenderingConfigOverride = LegacyRenderingConfig.DISCOVER_NEW_SINCE_LAST_ORDER_FOCUS,
    )

    @Produces
    fun produces(context: LayoutCompilerContext, buyModeTreatment: BuyModePdpTreatment?): RecommenderData? {
        return produced(context) {
            if (buyModeTreatment == null) return@produced null
            val journey = BuyModePdpExperimentPolicy.treatmentJourney(buyModeTreatment)
                as? BuyModeJourney.Returning ?: return@produced null
            val brandToken = context.brand?.token?.toToken<BRAND>() ?: return@produced null
            val fetched = fetcher.fetch(context, journey.anchor) ?: return@produced null
            val showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)
            val products = fetched.productTokens.map { token ->
                ProductForEnrichment(
                    token = token,
                    postSlottingCandidateSetId = fetched.postSlottingCandidateSetId,
                )
            }
            ProductPageMiniShopNewSinceLastOrderSduiData(
                anchor = journey.anchor,
                buyModeTreatment = buyModeTreatment,
                recommenderClassName = getRecommenderClassName(),
                recoveryKeys = products,
                showVerticalImagery = showVerticalImagery.takeIf { it },
            )
        }
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: ProductPageMiniShopNewSinceLastOrderSduiData,
        allRecommenderData: List<RecommenderData>,
    ): ProductPageMiniShopNewSinceLastOrderSduiData? {
        val retained = layoutPlanProvider.get(context, allRecommenderData)
            .retainedRecoveryKeys(MiniShopSlot.JOURNEY, context, ownData) ?: return null
        return ownData.copy(recoveryKeys = retained)
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageMiniShopNewSinceLastOrderSduiData,
        batch: TileBatch,
    ): List<Component> {
        if (context.brand?.token == null) return listOf()

        val timeZone = DateTimes.forTimeZoneSafe(requestInformationProvider.getIfInScope()?.timeZone)
        val orderedAt = data.anchor.withZone(timeZone)
        val dateFormat = if (orderedAt.year == clock.currentDateTime().withZone(timeZone).year) {
            FaireDateFormat.SHORT_DATE
        } else {
            FaireDateFormat.SHORT_DATE_WITH_YEAR
        }
        val title = stringTranslator.get(TITLE_KEY, mapOf("date" to dateFormatter.format(orderedAt, dateFormat)))
        val onView = BuyModePdpExperimentPolicy.onView(data.buyModeTreatment)
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = title,
                        placement = null,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinition(productContainerDefinition = CONTAINER),
                        ),
                        layoutElementDataAssignSettingsOnClientView = onView.mapNotNull { it.assignSetting?.settingName },
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            variant = ProductTileVariant.EVALUATE_TILE,
            componentName = MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL,
            componentContainerStyle = ProductPageCarouselStyleResolver.componentContainerStyle(isMobileApp),
            componentContainerData = ComponentContainerData.forProduct(
                productSurfaceContainer = PRODUCT_SURFACE_CONTAINER,
                productContainerVariant = PRODUCT_CONTAINER_VARIANT,
            ),
            onView = onView,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
                ),
            ),
        )
    }
}

internal data class ProductPageMiniShopNewSinceLastOrderSduiData(
    val anchor: DateTime,
    override val buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    override val recommenderClassName: String,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val showVerticalImagery: Boolean? = null,
) : MiniShopJourneyData {
    override val type: ComponentType = ComponentType.PRODUCT_TILE_CAROUSEL
    override val identifier: String? = null
    override val onClickEventName: String = MINI_BRAND_NEW_SINCE_LAST_ORDER_CAROUSEL
}
