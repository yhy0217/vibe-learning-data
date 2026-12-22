package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.PDP_SIMILAR_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_page.ProductPageSimilarProductsRecommendationService.Companion.SIMILAR_PRODUCTS_TITLE_STRING_KEY
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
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
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.VERTICALLY_EXPANDABLE_PRODUCT_GRID
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.settings.MobileBrandRefinementSetting.MOBILE_BRAND_REFINEMENT_PDP_261118
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EXPLANATION_KEY = "layout.api.product.similar-products.shopping-loop.explanation"

/** The PDP floor; the service already requires five products before offering the grid. */
private const val SIMILAR_PRODUCTS_GRID_MIN_TILES = 1

private const val MOBILE_AND_ABOVE_COLUMNS = 2
private const val TABLET_AND_ABOVE_COLUMNS = 4
private const val DESKTOP_AND_ABOVE_COLUMNS = 5
private const val PDP_REDESIGN_X_LARGE_AND_ABOVE_COLUMNS = 6

/**
 * Emits the product-page "products you might also like" grid as an SDUI [Component].
 *
 * The image carousel and find-similar root impression id are applied to the `LeanProductTile`s and the
 * xLarge column bump to the grid's column layout, all before tiles are built, so the renderable-tile
 * path gated by [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929] carries them too.
 *
 * Also serves the legacy LayoutElement product-page endpoint, which extracts
 * `Component.layoutElement`, when [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageSimilarProductsSduiProducerRecommender @Inject constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val similarProductsRecommendationService: ProductPageSimilarProductsRecommendationService,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val recommendationSubtitleResolver: RecommendationSubtitleResolver,
    private val gridSubtitleStyleResolver: ProductPageGridSubtitleStyleResolver,
) : ComponentProducerRecommender<ProductPageSimilarProductsSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = SIMILAR_PRODUCTS_GRID_MIN_TILES,
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (context.sessionData.isLoggedOut) return@produced null
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val grid = similarProductsRecommendationService.resolveGrid(
                context = context,
                productContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition("${context.requestInformation.platformId}$PDP_SIMILAR_PRODUCTS")
                    ?.productContainerDefinition,
            ) ?: return@produced null

            ProductPageSimilarProductsSduiData(
                recommenderClassName = getRecommenderClassName(),
                platformId = context.requestInformation.platformId,
                recoveryKeys = grid.rpcProducts.map { rpcProduct ->
                    ProductForEnrichment.fromProto(rpcProduct, postSlottingCandidateSetId = grid.postSlottingCandidateSetId)
                },
                showVerticalImagery = grid.showVerticalImagery,
                settingsToAssignOnClientView = grid.settingsToAssignOnClientView,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageSimilarProductsSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName
        val title = stringTranslator.get(SIMILAR_PRODUCTS_TITLE_STRING_KEY)

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = title,
                        placement = BOTTOM,
                        type = VERTICALLY_EXPANDABLE_PRODUCT_GRID,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(componentName),
                        ),
                        layoutElementDataAssignSettingsOnClientView = data.settingsToAssignOnClientView,
                        findSimilarRootImpressionId = context.parentImpressionId,
                    ).copy(showVerticalImagery = data.showVerticalImagery),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }

        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val explanation = recommendationSubtitleResolver.resolve(context) { stringTranslator.get(EXPLANATION_KEY) }
        val subtitleStyle = explanation.text?.let { gridSubtitleStyleResolver.resolve(context) }
        return productGridBuilder.buildExpandableProductGrid(
            context = context,
            data = data,
            batch = batch,
            title = title,
            subtitle = explanation.text,
            subtitleType = subtitleStyle?.type ?: TextStyleType.PARAGRAPH,
            subtitleColor = subtitleStyle?.color,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            componentContainerStyle = containerStyle(isMobileApp),
            columnLayoutOverride = columnLayout(context),
            applyProductTileImageCarousel = true,
            // This grid enables the carousel without ever animating its swipe hint.
            allowImageCarouselHint = false,
            findSimilarRootImpressionId = context.parentImpressionId,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor(context),
            ),
            onView = data.settingsToAssignOnClientView.map {
                Action(assignSetting = AssignSettingAction(settingName = it))
            } + explanation.onView,
            expandButtonVariant = expandButtonVariant(context),
        )
    }

    /**
     * The refined app PDP ([MOBILE_BRAND_REFINEMENT_PDP_261118]) shows "Show N more" as a secondary button instead of
     * the underlined link the `TERTIARY` default draws. Only the iOS and Android apps get it, so web skips the read.
     */
    private fun expandButtonVariant(context: LayoutCompilerContext): ButtonElement.ButtonVariant {
        val requestInformation = context.requestInformation
        if (!requestInformation.isIosApp && !requestInformation.isAndroidApp) {
            return ButtonElement.ButtonVariant.TERTIARY
        }
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
            ?: return ButtonElement.ButtonVariant.TERTIARY
        return if (settings.get(retailerSessionData, MOBILE_BRAND_REFINEMENT_PDP_261118)) {
            ButtonElement.ButtonVariant.SECONDARY
        } else {
            ButtonElement.ButtonVariant.TERTIARY
        }
    }

    /**
     * `SDUIGridComponentConverter` lays this grid out as 2 / 4 / 5 columns, where
     * [RecommenderProductGridBuilder]'s expandable preset defaults to 2 / 5. The PDP redesign widens
     * the section to fit a 6th xLarge tile per row.
     */
    private fun columnLayout(context: LayoutCompilerContext): SDUIGridComponentFactory.ColumnLayoutSpec {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        val isPdpRedesignEnabled = retailerSessionData != null && PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(
            settings,
            retailerSessionData,
        )
        return SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
            responsiveNumColumns = ResponsiveInt(
                mobileAndAbove = MOBILE_AND_ABOVE_COLUMNS,
                tabletAndAbove = TABLET_AND_ABOVE_COLUMNS,
                desktopAndAbove = DESKTOP_AND_ABOVE_COLUMNS,
                xLargeAndAbove = if (isPdpRedesignEnabled) PDP_REDESIGN_X_LARGE_AND_ABOVE_COLUMNS else null,
            ),
        )
    }

    /** Container spacing `SDUIGridComponentConverter` renders for a product-page grid. */
    private fun containerStyle(
        isMobileApp: Boolean,
    ): SDUIComponentContainerFactory.ComponentContainerStyleSpec = if (isMobileApp) {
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

    private fun renderableTileAdaptor(context: LayoutCompilerContext): RenderableProductTileAdaptor? =
        renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
        )
}

internal data class ProductPageSimilarProductsSduiData(
    override val recommenderClassName: String,
    val platformId: String,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val showVerticalImagery: Boolean?,
    val settingsToAssignOnClientView: List<String>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.VERTICALLY_EXPANDABLE_PRODUCT_GRID
    override val placement: LayoutElement.Placement? = BOTTOM

    /** Platform-scoped "products you might also like" name. */
    override val onClickEventName: String
        get() = "$platformId$PDP_SIMILAR_PRODUCTS"
}
