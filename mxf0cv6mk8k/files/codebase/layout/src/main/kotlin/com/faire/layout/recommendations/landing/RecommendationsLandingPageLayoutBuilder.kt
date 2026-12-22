package com.faire.layout.recommendations.landing

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames.RECOMMENDATIONS_LANDING_PAGE_BUY_IT_AGAIN_PRODUCTS_GRID
import com.faire.layout.OnClickEventNames.RECOMMENDATIONS_LANDING_PAGE_FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS_GRID
import com.faire.layout.OnClickEventNames.RECOMMENDATIONS_LANDING_PAGE_RECENTLY_VIEWED_PRODUCTS_GRID
import com.faire.layout.OnClickEventNames.RECOMMENDATIONS_LANDING_PAGE_SIMILAR_PRODUCTS_V2_GRID
import com.faire.layout.SDUISectionFactory
import com.faire.layout.SDUIViewLayoutFactory
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.ColumnListLayout
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.RecommendationsLandingPageType
import com.faire.proto.data.RecommendationsLandingPageType.BUY_IT_AGAIN_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.RECENTLY_VIEWED_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN
import com.faire.proto.data.RecommendationsLandingPageType.SIMILAR_PRODUCTS_V2
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.data.ViewLayout
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MOBILE_AND_ABOVE_COLUMNS = 2
private const val TABLET_AND_ABOVE_COLUMNS = 4
private const val DESKTOP_AND_ABOVE_COLUMNS = 5
private const val X_LARGE_AND_ABOVE_COLUMNS = 6
private const val IMPRESSION_PATH = "layout-v3-recommendations-landing-page"

@Singleton
internal class RecommendationsLandingPageLayoutBuilder @Inject internal constructor(
    private val tileService: TileService,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val impressionsRecorder: ImpressionsRecorder,
    private val findSimilarTilePostProcessor: FindSimilarTilePostProcessor,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) {
    fun buildViewLayout(
        retailerSessionData: RetailerSessionData,
        type: RecommendationsLandingPageType,
        productTokens: List<Token<PRODUCT>>,
        requestId: String,
        requestString: String,
    ): ViewLayout {
        val componentName = componentName(type)
        val productContainerDefinition = ComponentContainerDefinitionConverter
            .getComponentContainerDefinition(componentName)
            ?.productContainerDefinition
        val componentContainerData = productContainerDefinition?.let {
            ComponentContainerData.forProduct(it.productSurfaceContainer, it.productContainerVariant)
        }

        val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
            requestString = requestString,
            path = IMPRESSION_PATH,
            requestId = requestId,
            componentContainerData = listOfNotNull(componentContainerData),
        )

        if (productTokens.isEmpty()) return createViewLayout(sections = listOf(), requestId = requestId)

        val tileResults = tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = productTokens.map { it.id },
            displayPage = ComponentDisplayPage.RECOMMENDATIONS_LANDING_PAGE,
            renderingConfig = LegacyRenderingConfig.DISCOVER,
            filterRestrictedProducts = true,
        )
        if (tileResults.productTiles.isEmpty()) return createViewLayout(sections = listOf(), requestId = requestId)

        val tilesWithKnownBrand = tileResults.productTiles.filter {
            val brandToken = it.product?.brandToken
            brandToken != null && tileResults.brands.containsKey(brandToken)
        }
        if (tilesWithKnownBrand.isEmpty()) return createViewLayout(sections = listOf(), requestId = requestId)

        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = retailerSessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
        )
        val tiles = findSimilarTilePostProcessor.buildTilesWithVisualOverwhelmHide(
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = renderableTileAdaptor),
            hasFindSimilar = tilesWithKnownBrand.any { it.findSimilarProductsMetadata != null },
        ) { tileRendering ->
            SDUIProductTileFactory.buildTiles(
                leanProductTiles = tilesWithKnownBrand,
                isMobileApp = isMobileApp,
                variant = ProductTileVariant.DISCOVERY_TILE,
                brandSource = SDUIProductTileFactory.TileBrandSource.MultipleBrands(
                    tileResults.brands.mapKeys { it.key.toToken<BRAND>() },
                ),
                urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true),
                navigationResolver = sduiNavigationLinkResolver,
                skipTileOnMissingBrand = true,
                tileRendering = tileRendering,
            )
        }
        if (tiles.isEmpty()) return createViewLayout(sections = listOf(), requestId = requestId)

        val gridComponent = SDUIGridComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            gridStyle = SDUIGridComponentFactory.StyleSpec(
                columnLayout = SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
                    responsiveNumColumns = ResponsiveInt(
                        mobileAndAbove = MOBILE_AND_ABOVE_COLUMNS,
                        tabletAndAbove = TABLET_AND_ABOVE_COLUMNS,
                        desktopAndAbove = DESKTOP_AND_ABOVE_COLUMNS,
                        xLargeAndAbove = X_LARGE_AND_ABOVE_COLUMNS,
                    ),
                ),
                rowSpacing = if (isMobileApp) Spacing.R else Spacing.L,
                columnSpacing = if (isMobileApp) Spacing.XS else Spacing.R,
            ),
            tiles = tiles,
            text = SDUIGridComponentFactory.TextSpec(
                title = SDUITextFactory.createSDUIText(
                    content = stringTranslator.get(titleKey(type)),
                    type = TextStyleType.PAGE_HEADER,
                ),
            ),
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = true,
                requestId = requestId,
                componentContainerData = componentContainerData,
            ),
        )

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = recordedImpressionRequest,
            containerName = componentName,
            tiles = tilesWithKnownBrand,
            brandsByToken = tileResults.brands,
            productSurfaceContainer = productContainerDefinition?.productSurfaceContainer,
            productContainerVariant = productContainerDefinition?.productContainerVariant,
        )

        val section = SDUISectionFactory.createLayoutSection(
            components = listOf(gridComponent),
            layout = SDUISectionFactory.createColumnListLayout(
                responsiveColumns = ColumnListLayout.ResponsiveColumns(
                    mobileAndAbove = listOf(ColumnListLayout.Column(componentIndices = listOf(0))),
                ),
            ),
            sectionPosition = 1,
            style = SectionStyle(
                responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                responsiveBottomPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
            ),
        )

        return createViewLayout(sections = listOf(section), requestId = requestId)
    }

    private fun createViewLayout(sections: List<Section>, requestId: String): ViewLayout {
        return SDUIViewLayoutFactory.createViewLayout(
            sections = sections,
            displayPageType = DisplayPageType.RECOMMENDATIONS_LANDING_PAGE,
            viewInstanceIdentifier = VIEW_INSTANCE_IDENTIFIER,
            requestId = requestId,
        )
    }

    private fun componentName(type: RecommendationsLandingPageType): String = when (type) {
        RECENTLY_VIEWED_PRODUCTS -> RECOMMENDATIONS_LANDING_PAGE_RECENTLY_VIEWED_PRODUCTS_GRID
        BUY_IT_AGAIN_PRODUCTS -> RECOMMENDATIONS_LANDING_PAGE_BUY_IT_AGAIN_PRODUCTS_GRID
        SIMILAR_PRODUCTS_V2 -> RECOMMENDATIONS_LANDING_PAGE_SIMILAR_PRODUCTS_V2_GRID
        FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS -> RECOMMENDATIONS_LANDING_PAGE_FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS_GRID
        RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN -> throw IllegalArgumentException("Unsupported recommendation type $type")
    }

    private fun titleKey(type: RecommendationsLandingPageType): String = when (type) {
        RECENTLY_VIEWED_PRODUCTS -> "layout.recommendations_landing_page.recently_viewed_products.title"
        BUY_IT_AGAIN_PRODUCTS -> "layout.recommendations_landing_page.buy_it_again_products.title"
        SIMILAR_PRODUCTS_V2 -> "layout.recommendations_landing_page.similar_products_v2.title"
        FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS ->
            "layout.recommendations_landing_page.frequently_bought_together_products.title"
        RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN -> throw IllegalArgumentException("Unsupported recommendation type $type")
    }

    companion object {
        const val VIEW_INSTANCE_IDENTIFIER = "recommendations_landing_page"
    }
}
