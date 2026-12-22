package com.faire.layout.brand_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.events.ComponentContainerData
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_MIN_LIMIT
import com.faire.layout.OnClickEventNames.BRAND_PAGE_FAIRE_SOURCE_MINI_SHOP_PRODUCT_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.components.FaireSourceMiniShopCarouselHeader
import com.faire.layout.components.FaireSourceMiniShopComponentProvider
import com.faire.layout.components.FaireSourceMiniShopSource
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.FaireSourceProductsService
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.RecommenderProductGridBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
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
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.GridComponent
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.LayoutElement.Type.VERTICALLY_EXPANDABLE_PRODUCT_GRID
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.Spacing
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the brand-page Faire Source mini shop product grid as an SDUI [Component] directly.
 * Data fetching is via [FaireSourceProductsService].
 *
 * [convert] renders this grid differently per platform: an expandable grid on app, and a
 * clip-truncated grid (with an extra xLarge column) on web.
 *
 * Also serves the legacy LayoutElement-only brand-page endpoint (`POST /api/v3/layout/brand-page`):
 * [convert] wraps an equivalent [com.faire.proto.data.LayoutElement] instead of building the native
 * SDUI component when [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since
 * that endpoint extracts `Component.layoutElement` and would otherwise silently drop this grid.
 * That element keeps the legacy `mini_shop` click-event identifier (the SDUI component name drops
 * it) so page-load analytics stay continuous.
 */
@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
class BrandPageFaireSourceMiniShopProductGridSduiRecommender @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val faireSourceProductsService: FaireSourceProductsService,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val faireSourceMiniShopComponentProvider: FaireSourceMiniShopComponentProvider,
    private val settings: Settings,
) : ComponentProducerRecommender<BrandPageFaireSourceMiniShopProductGridUpdatedData>(), BrandPageRecommender {
    override val config = RecommenderConfig(
        maxTileOverride = MAXIMUM_RECOMMENDATION_TILES,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        carouselGate: BrandPageCarouselGate,
    ): RecommenderData? = carouselGate.produced(
        recommender = this,
        context = context,
    ) {
        resolveUpdatedData(context)
    }

    internal fun resolveUpdatedData(
        context: LayoutCompilerContext,
    ): BrandPageFaireSourceMiniShopProductGridUpdatedData? {
        if (RetailerSessionData.fromSessionData(context.sessionData) == null) return null

        val retailerToken = context.retailerTokenOptional ?: return null
        val brandToken = context.brandPageToken

        val isFbfBrandAndRetailer = faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
            fulfilledByFaireStatus = context.brand?.fulfilledByFaireStatus ?: FulfilledByFaireStatusType.NOT_ENROLLED,
            retailerToken = retailerToken,
        )
        if (!isFbfBrandAndRetailer) {
            return null
        }

        val rankedProducts = faireSourceProductsService.getRankedProducts(
            retailerToken = retailerToken,
            brandToken = brandToken,
            maxProducts = MAXIMUM_RECOMMENDATION_TILES,
            productToken = null,
            requestId = context.requestId,
            surface = FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP,
        )
        if (rankedProducts.isEmpty()) {
            return null
        }

        return BrandPageFaireSourceMiniShopProductGridUpdatedData(
            recoveryKeys = rankedProducts.map { ProductForEnrichment.fromProto(it) },
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageFaireSourceMiniShopProductGridUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val isApp = requestInformation?.isMobileApp == true
        val platformId = requestInformation?.platformId ?: UNKNOWN_PLATFORM_ID

        if (context.convertToLegacyLayoutElementComponents) {
            val legacyOnClickEventName = "$platformId$BRAND_PAGE_FAIRE_SOURCE_MINI_SHOP_PRODUCT_GRID"
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = null,
                        placement = BOTTOM,
                        type = VERTICALLY_EXPANDABLE_PRODUCT_GRID,
                        loggingData = ComponentLoggingData(
                            requestId = context.requestId,
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(legacyOnClickEventName),
                        ),
                        onClickEventName = legacyOnClickEventName,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }

        val componentName = "$platformId$COMPONENT_NAME_SUFFIX"
        val componentContainerData = ComponentContainerDefinitionConverter.getProductComponentContainerData(componentName)
        val tileRendering = ProductTileRenderingSpec(
            renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = context.sessionData,
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            ),
        )

        if (context.brandPageCarouselPresentation.renderFaireSourceAsInlineCarousel) {
            val minProductsToShow = settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT)
            val miniShopHeader = if (data.recoveryKeys.size >= minProductsToShow) {
                fetchMiniShopHeader(context)
            } else {
                null
            }
            return buildMiniShopFeedCarousel(
                context = context,
                data = data,
                batch = batch,
                componentName = componentName,
                componentContainerData = componentContainerData,
                tileRendering = tileRendering,
                header = miniShopHeader,
            )
        }

        return if (isApp) {
            productGridBuilder.buildExpandableProductGrid(
                context = context,
                data = data,
                batch = batch,
                title = null,
                componentName = componentName,
                componentContainerData = componentContainerData,
                componentContainerStyle = FAIRE_SOURCE_MINI_SHOP_GRID_CONTAINER_STYLE,
                tileRendering = tileRendering,
            )
        } else {
            productGridBuilder.buildLargeProductGrid(
                context = context,
                data = data,
                batch = batch,
                title = null,
                componentName = componentName,
                componentContainerData = componentContainerData,
                columnLayoutOverride = SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
                    responsiveNumColumns = ResponsiveInt(
                        mobileAndAbove = WEB_MOBILE_AND_ABOVE_COLUMNS,
                        tabletAndAbove = WEB_TABLET_AND_ABOVE_COLUMNS,
                        desktopAndAbove = WEB_DESKTOP_AND_ABOVE_COLUMNS,
                        xLargeAndAbove = WEB_XLARGE_AND_ABOVE_COLUMNS,
                    ),
                ),
                truncationBehaviour = clipTruncation(WEB_CLIP_MAX_ROWS_TABLET_AND_ABOVE),
                responsiveTruncationBehaviour = GridComponent.ResponsiveTruncationBehaviour(
                    tabletAndAbove = clipTruncation(WEB_CLIP_MAX_ROWS_TABLET_AND_ABOVE),
                    mobileAndAbove = clipTruncation(WEB_CLIP_MAX_ROWS_MOBILE_AND_ABOVE),
                ),
                componentContainerStyle = FAIRE_SOURCE_MINI_SHOP_GRID_CONTAINER_STYLE,
                tileRendering = tileRendering,
            )
        }
    }

    private fun fetchMiniShopHeader(context: LayoutCompilerContext): FaireSourceMiniShopCarouselHeader? {
        val brandName = context.brand?.name ?: return null
        val requestId = context.requestId ?: return null
        return faireSourceMiniShopComponentProvider.getCarouselHeader(
            brandToken = context.brandPageToken,
            brandName = brandName,
            requestId = requestId,
            source = FaireSourceMiniShopSource.BRAND_PAGE,
            isMobileApp = context.platform == Platform.APP,
        )
    }

    private fun buildMiniShopFeedCarousel(
        context: LayoutCompilerContext,
        data: BrandPageFaireSourceMiniShopProductGridUpdatedData,
        batch: TileBatch,
        componentName: String,
        componentContainerData: ComponentContainerData?,
        tileRendering: ProductTileRenderingSpec,
        header: FaireSourceMiniShopCarouselHeader?,
    ): List<Component> {
        val carousels = productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = header?.title?.text.orEmpty(),
            componentName = componentName,
            componentContainerData = componentContainerData,
            subtitle = header?.subTitle?.text,
            legacyCtaButton = header?.ctaButton,
            onView = header?.onView.orEmpty(),
            slateActionFallbackLabel = header?.shopAllLabel,
            tileRendering = tileRendering,
        )
        if (header == null) return carousels

        return carousels.map { applyMiniShopHeaderSuffixCta(component = it, header = header) }
    }

    private fun applyMiniShopHeaderSuffixCta(component: Component, header: FaireSourceMiniShopCarouselHeader): Component {
        val carousel = component.carouselComponent ?: return component
        val subTitle = carousel.subTitle ?: return component
        return component.copy(
            carouselComponent = SDUICarouselComponentFactory.updateSubTitle(
                carouselComponent = carousel,
                subTitle = subTitle.copy(
                    suffixCTA = header.subTitle.suffixCTA,
                    suffixCTAOnClick = header.subTitle.suffixCTAOnClick,
                ),
            ),
        )
    }

    private fun clipTruncation(maxRows: Int): GridComponent.TruncationBehaviour =
        GridComponent.TruncationBehaviour(clip = GridComponent.ClippedTruncationBehaviour(maxRows = maxRows))

    companion object {
        const val MAXIMUM_RECOMMENDATION_TILES = 12

        private const val UNKNOWN_PLATFORM_ID = "unknown"
        private const val COMPONENT_NAME_SUFFIX = "_brand_page_faire_source_product_grid"

        private const val WEB_MOBILE_AND_ABOVE_COLUMNS = 2
        private const val WEB_TABLET_AND_ABOVE_COLUMNS = 4
        private const val WEB_DESKTOP_AND_ABOVE_COLUMNS = 5
        private const val WEB_XLARGE_AND_ABOVE_COLUMNS = 6
        private const val WEB_CLIP_MAX_ROWS_TABLET_AND_ABOVE = 2
        private const val WEB_CLIP_MAX_ROWS_MOBILE_AND_ABOVE = 4
    }
}

/**
 * Container styling for the brand-page Faire Source mini shop grid: responsive `XXL`/`R`
 * horizontal margins and responsive `L`/`R` bottom spacing.
 *
 * [SDUIComponentContainerFactory.VerticalSpacing] can't express a simple top spacing alongside a
 * responsive bottom spacing. `SPACING_NONE` is a visual no-op, so a simple top spacing is omitted
 * rather than the builder modelling a redundant value.
 */
private val FAIRE_SOURCE_MINI_SHOP_GRID_CONTAINER_STYLE: SDUIComponentContainerFactory.ComponentContainerStyleSpec =
    SDUIComponentContainerFactory.ComponentContainerStyleSpec(
        horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
            ResponsiveSpacing(
                tabletAndAbove = Spacing.XXL,
                mobileAndAbove = Spacing.R,
            ),
        ),
        verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
            responsiveBottomSpacing = ResponsiveSpacing(
                tabletAndAbove = Spacing.L,
                mobileAndAbove = Spacing.R,
            ),
        ),
    )

data class BrandPageFaireSourceMiniShopProductGridUpdatedData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val onClickEventName: String? = null
    override val type: ComponentType? = ComponentType.VERTICALLY_EXPANDABLE_PRODUCT_GRID
    override val showVerticalImagery: Boolean? = null
}
