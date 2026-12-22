package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductGridBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.GridComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.scope.LegacyRenderingConfig.EVALUATE
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MORE_FROM_BRAND_GRID_MIN_PRODUCTS = 1

private const val PDP_LARGE_PRODUCT_GRID_CLIP_MAX_ROWS = 2
private const val PDP_LARGE_PRODUCT_GRID_MOBILE_CLIP_MAX_ROWS = 5

/**
 * Emits the product-page mini-shop more-from-brand / frequently-bought-together grid as an SDUI
 * `LARGE_PRODUCT_GRID` [Component] directly, fetching products via [MoreFromBrandGridProductsFetcher].
 * Delegates cross-slot coordination in [finalAdjustment] to [MiniShopLayoutPlanProvider].
 *
 * Also serves the legacy LayoutElement product-page endpoint: [convert] wraps an equivalent
 * [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement`.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageMiniShopMoreFromBrandSduiProducerRecommender @Inject constructor(
    private val moreFromBrandGridProductsFetcher: MoreFromBrandGridProductsFetcher,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val settings: Settings,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val layoutPlanProvider: MiniShopLayoutPlanProvider,
) : ComponentProducerRecommender<ProductPageMiniShopMoreFromBrandSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = MORE_FROM_BRAND_GRID_MIN_PRODUCTS,
        maxTileOverride = ProductPageMiniShopLayoutHelper.MORE_FROM_BRAND_MAX_RESULTS,
        badgeRenderingConfigOverride = EVALUATE,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext, buyModeTreatment: BuyModePdpTreatment?): RecommenderData? {
        return produced(context) {
            val treatment = buyModeTreatment ?: BuyModePdpTreatment.Ineligible
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)

            context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            val products = moreFromBrandGridProductsFetcher.fetch(
                context = context,
                productContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition("${context.requestInformation.platformId}$PDP_MORE_FROM_MAKER")
                    ?.productContainerDefinition,
                expandCandidatePool = BuyModePdpExperimentPolicy.treatmentJourney(treatment) != null,
            ) ?: return@produced null
            if (products.isEmpty()) return@produced null

            if (retailerSessionData != null) {
                settings.getAndRecordAssignment(retailerSessionData, PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629)
            }

            val showVerticalImagery = context.brand?.token?.toToken<BRAND>()?.let { brandToken ->
                shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)
            } ?: false

            ProductPageMiniShopMoreFromBrandSduiData(
                buyModeTreatment = treatment,
                recommenderClassName = getRecommenderClassName(),
                recoveryKeys = products,
                platformId = context.requestInformation.platformId,
                showVerticalImagery = if (showVerticalImagery) true else null,
            )
        }
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: ProductPageMiniShopMoreFromBrandSduiData,
        allRecommenderData: List<RecommenderData>,
    ): ProductPageMiniShopMoreFromBrandSduiData? {
        val tokens = layoutPlanProvider.get(context, allRecommenderData).productsFor(MiniShopSlot.GRID)
            ?: return null
        return ownData.withProductTokens(tokens.map { it.id })
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageMiniShopMoreFromBrandSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val isWeb = requestInformationProvider.getIfInScope()?.isWeb == true

        if (context.convertToLegacyLayoutElementComponents) {
            val components = listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = null,
                        placement = null,
                        type = LayoutElement.Type.LARGE_PRODUCT_GRID,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(data.onClickEventName),
                        ),
                        onClickEventName = data.onClickEventName,
                        retailerIdentifier = context.retailerTokenOptional?.id,
                        layoutElementDataAssignSettingsOnClientView = listOf(MFB_SEARCH_MIGRATION_260707.name),
                    ).copy(
                        impressionPathOverride = context.identifier?.let { "/api/product/$it/more-from-brand" },
                        showVerticalImagery = null,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
            return BuyModePdpExperimentPolicy.withExposure(components, data.buyModeTreatment)
        }

        val clipWeb = GridComponent.TruncationBehaviour(
            clip = GridComponent.ClippedTruncationBehaviour(maxRows = PDP_LARGE_PRODUCT_GRID_CLIP_MAX_ROWS),
        )
        val clipMobile = GridComponent.TruncationBehaviour(
            clip = GridComponent.ClippedTruncationBehaviour(maxRows = PDP_LARGE_PRODUCT_GRID_MOBILE_CLIP_MAX_ROWS),
        )

        val components = productGridBuilder.buildLargeProductGrid(
            context = context,
            data = data,
            batch = batch,
            title = null,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            variant = ProductTileVariant.EVALUATE_TILE,
            componentContainerStyle = componentContainerStyle(isMobileApp),
            truncationBehaviour = if (isWeb) clipWeb else clipMobile,
            responsiveTruncationBehaviour = GridComponent.ResponsiveTruncationBehaviour(
                desktopAndAbove = clipWeb,
                tabletAndAbove = clipWeb,
                mobileAndAbove = clipMobile,
            ),
            columnLayoutOverride = redesignColumnLayoutOverride(context, isMobileApp),
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
                ),
                includeBrandInfo = false,
            ),
            applyProductTileImageCarousel = true,
        )

        val assignSettingAction = Action(assignSetting = AssignSettingAction(settingName = MFB_SEARCH_MIGRATION_260707.name))
        return BuyModePdpExperimentPolicy.withExposure(
            components.map { it.copy(onView = it.onView + assignSettingAction) },
            data.buyModeTreatment,
        )
    }

    private fun componentContainerStyle(
        isMobileApp: Boolean,
    ): SDUIComponentContainerFactory.ComponentContainerStyleSpec =
        if (isMobileApp) {
            SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(Spacing.R),
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
                    bottomSpacing = Spacing.S,
                ),
            )
        } else {
            SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    ResponsiveSpacing(desktopAndAbove = Spacing.SPACING_NONE, mobileAndAbove = Spacing.R),
                ),
            )
        }

    // On the PDP redesign, the section is widened to fit a 6th tile per row at the xLarge web
    // breakpoint; RecommenderProductGridBuilder's LARGE grid style otherwise leaves xLargeAndAbove
    // unset (falling back to the 5-column desktop shape), so override it here to avoid an empty
    // tile-sized slot at the right edge of the section. Matches
    // ProductPageLayoutCompiler's equivalent grid bump for the SDUI mini-shop path.
    private fun redesignColumnLayoutOverride(
        context: LayoutCompilerContext,
        isMobileApp: Boolean,
    ): SDUIGridComponentFactory.ColumnLayoutSpec? {
        if (isMobileApp) return null
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        if (!PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(settings, retailerSessionData)) return null

        return SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
            responsiveNumColumns = ResponsiveInt(
                mobileAndAbove = 2,
                tabletAndAbove = 4,
                desktopAndAbove = 5,
                xLargeAndAbove = 6,
            ),
        )
    }

    private fun ProductPageMiniShopMoreFromBrandSduiData.withProductTokens(
        tokens: List<String>,
    ): ProductPageMiniShopMoreFromBrandSduiData {
        val recoveryKeysByToken = recoveryKeys.associateBy { it.token }
        return copy(
            recoveryKeys = tokens.map { token ->
                val productToken = token.toToken<PRODUCT>()
                recoveryKeysByToken[productToken] ?: ProductForEnrichment(token = productToken)
            },
        )
    }
}

internal data class ProductPageMiniShopMoreFromBrandSduiData(
    override val buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    override val recommenderClassName: String,
    override val recoveryKeys: List<ProductForEnrichment>,
    val platformId: String,
    override val showVerticalImagery: Boolean?,
) : MiniShopRecommenderData, RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.LARGE_PRODUCT_GRID

    /** Platform-scoped "more from maker" name, matching the legacy recommender's grid. */
    override val onClickEventName: String
        get() = "$platformId$PDP_MORE_FROM_MAKER"
}
