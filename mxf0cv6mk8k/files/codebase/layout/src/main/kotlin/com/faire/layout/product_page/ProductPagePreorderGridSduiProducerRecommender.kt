package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.PDP_EVERGREEN_PREORDERS_GRID
import com.faire.layout.OnClickEventNames.SHOP_ALL_BUTTON
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductGridBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonComponentFactory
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
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.Component
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.GridComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.INLINE
import com.faire.proto.data.LayoutElement.Type.LARGE_PRODUCT_GRID
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageLayoutRequest.GridSize.MOBILE
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val NUM_PREORDER_PRODUCTS_GRID = 15
private const val GRID_WIDTH = 5

private const val NUM_PREORDER_PRODUCTS_GRID_MOBILE = 8
private const val GRID_WIDTH_MOBILE = 2

private const val MIN_GRID_ROWS = 2

private const val PDP_LARGE_PRODUCT_GRID_WEB_CLIP_MAX_ROWS = 2
private const val PDP_LARGE_PRODUCT_GRID_MOBILE_CLIP_MAX_ROWS = 5

private const val APP_TABLET_AND_ABOVE_COLUMNS = 4
private const val DESKTOP_AND_ABOVE_COLUMNS = 5
private const val MOBILE_AND_ABOVE_COLUMNS = 2

private const val PREORDER_GRID_MIN_TILES = 1

private const val SHOP_ALL_STRING_KEY = "categories.shop_all"
private const val CTA_CLICK_EVENT_NAME = "product_info-layout_element_cta-click"

private val MOBILE_CLIP_TRUNCATION = GridComponent.TruncationBehaviour(
    clip = GridComponent.ClippedTruncationBehaviour(maxRows = PDP_LARGE_PRODUCT_GRID_MOBILE_CLIP_MAX_ROWS),
)
private val WEB_CLIP_TRUNCATION = GridComponent.TruncationBehaviour(
    clip = GridComponent.ClippedTruncationBehaviour(maxRows = PDP_LARGE_PRODUCT_GRID_WEB_CLIP_MAX_ROWS),
)
private val RESPONSIVE_CLIP_TRUNCATION = GridComponent.ResponsiveTruncationBehaviour(
    desktopAndAbove = WEB_CLIP_TRUNCATION,
    tabletAndAbove = WEB_CLIP_TRUNCATION,
    mobileAndAbove = MOBILE_CLIP_TRUNCATION,
)

/**
 * The grid is mobile-app only, and `SDUIGridComponentConverter` lays a `LARGE_PRODUCT_GRID` out as
 * 2 / 4 / 5 columns, where [RecommenderProductGridBuilder]'s large-grid preset defaults to 2 / 5.
 */
private val APP_COLUMN_LAYOUT = SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
    responsiveNumColumns = ResponsiveInt(
        mobileAndAbove = MOBILE_AND_ABOVE_COLUMNS,
        tabletAndAbove = APP_TABLET_AND_ABOVE_COLUMNS,
        desktopAndAbove = DESKTOP_AND_ABOVE_COLUMNS,
    ),
)

private val GRID_CONTAINER_STYLE = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
    horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(Spacing.R),
    verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
        bottomSpacing = Spacing.S,
    ),
)

/**
 * Emits the product-page evergreen-preorder grid as an SDUI `LARGE_PRODUCT_GRID` [Component] (plus the
 * "Shop All" button below it on SDUI requests): a mobile-app-only grid shown on preorderable products
 * that lists the rest of the brand's latest preorder season. The season, lineup, and brand-page CTA link
 * are resolved by [PreorderSeasonLineupResolver], and both components come out of the same [convert].
 *
 * Also serves the legacy LayoutElement product-page endpoint: [convert] wraps an equivalent
 * [LayoutElement] instead of building the native SDUI components when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement`.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPagePreorderGridSduiProducerRecommender @Inject constructor(
    private val preorderSeasonLineupResolver: PreorderSeasonLineupResolver,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<ProductPagePreorderGridSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = PREORDER_GRID_MIN_TILES,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (context.sessionData.isLoggedOut) return@produced null
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val product = context.product ?: return@produced null
            if (product.preorderable != true) return@produced null
            if (!context.requestInformation.isMobileApp) return@produced null

            val brandToken = product.brandToken?.toToken<BRAND>() ?: return@produced null
            val productToken = product.token?.toToken<PRODUCT>() ?: return@produced null

            val isMobileGrid = context.typedRequest<ProductPageLayoutRequest>()?.gridSize == MOBILE
            val numProducts = if (isMobileGrid) NUM_PREORDER_PRODUCTS_GRID_MOBILE else NUM_PREORDER_PRODUCTS_GRID
            val gridWidth = if (isMobileGrid) GRID_WIDTH_MOBILE else GRID_WIDTH
            val minProducts = MIN_GRID_ROWS * gridWidth

            val lineup = preorderSeasonLineupResolver.resolve(
                brandToken = brandToken,
                numProducts = numProducts,
                minProducts = minProducts,
                excludeProductToken = productToken,
            ) ?: return@produced null

            ProductPagePreorderGridSduiData(
                platformId = context.requestInformation.platformId,
                mainText = lineup.seasonName,
                ctaLink = lineup.ctaLink,
                recoveryKeys = PreorderGridRowTruncator.toWholeRows(lineup.productTokens, numProducts, gridWidth, minProducts)
                    .map { ProductForEnrichment(token = it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPagePreorderGridSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName
        val ctaText = stringTranslator.get(SHOP_ALL_STRING_KEY)

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = data.mainText,
                        placement = INLINE,
                        type = LARGE_PRODUCT_GRID,
                        ctaText = ctaText,
                        ctaLink = data.ctaLink,
                    ).copy(buttonCtaText = ctaText),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }

        val ctaOnClick = ctaOnClick(context, data)
        val gridComponents = productGridBuilder.buildLargeProductGrid(
            context = context,
            data = data,
            batch = batch,
            title = data.mainText,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            variant = ProductTileVariant.EVALUATE_TILE,
            componentContainerStyle = GRID_CONTAINER_STYLE,
            columnLayoutOverride = APP_COLUMN_LAYOUT,
            truncationBehaviour = MOBILE_CLIP_TRUNCATION,
            responsiveTruncationBehaviour = RESPONSIVE_CLIP_TRUNCATION,
            ctaButton = SDUIButton(
                button = ButtonUIElement(
                    variant = ButtonUIElement.ButtonVariant.TERTIARY,
                    label = ctaText,
                    contentDescription = ctaText,
                    size = ButtonUIElement.ButtonSize.MEDIUM,
                ),
                onClick = ctaOnClick,
            ),
            tileRendering = ProductTileRenderingSpec(
                includeBrandInfo = false,
                renderableTileAdaptor = renderableTileAdaptor(context),
            ),
        )
        if (gridComponents.isEmpty()) return listOf()

        return gridComponents + listOfNotNull(shopAllButtonComponent(context, data, ctaText, ctaOnClick))
    }

    /**
     * The "Shop All" button is a separate component below the grid, and only on SDUI requests — the legacy
     * endpoint never carried it (its sibling `BUTTON` element required `isSDUI`).
     */
    private fun shopAllButtonComponent(
        context: LayoutCompilerContext,
        data: ProductPagePreorderGridSduiData,
        ctaText: String,
        ctaOnClick: List<Action>,
    ): Component? {
        if (context.typedRequest<ProductPageLayoutRequest>()?.isSDUI != true) return null

        return SDUIButtonComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(Spacing.R),
            ),
            buttonStyle = SDUIButtonComponentFactory.StyleSpec(
                variant = ButtonUIElement.ButtonVariant.PRIMARY,
            ),
            label = ctaText,
            onClick = ctaOnClick,
            contentDescription = ctaText,
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = "${data.onClickEventName}$SHOP_ALL_BUTTON",
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
            ),
            elementLoggingData = ElementLoggingData(),
        )
    }

    /**
     * Navigate plus the CTA click event the legacy grid and button converters both attached, keyed on the grid's
     * own event name.
     */
    private fun ctaOnClick(
        context: LayoutCompilerContext,
        data: ProductPagePreorderGridSduiData,
    ): List<Action> = listOf(
        Action(navigate = NavigateAction(link = data.ctaLink)),
        Action(
            logEvent = LoggingAction(
                eventName = CTA_CLICK_EVENT_NAME,
                parameters = listOfNotNull(data.onClickEventName, context.requestId),
            ),
        ),
    )

    private fun renderableTileAdaptor(context: LayoutCompilerContext): RenderableProductTileAdaptor? =
        renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
        )
}

internal data class ProductPagePreorderGridSduiData(
    override val recommenderClassName: String? = null,
    val platformId: String,
    val mainText: String,
    val ctaLink: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.LARGE_PRODUCT_GRID
    override val showVerticalImagery: Boolean? = null

    /** Platform-scoped evergreen-preorder grid name, matching the legacy recommender's element. */
    override val onClickEventName: String
        get() = "$platformId$PDP_EVERGREEN_PREORDERS_GRID"
}
