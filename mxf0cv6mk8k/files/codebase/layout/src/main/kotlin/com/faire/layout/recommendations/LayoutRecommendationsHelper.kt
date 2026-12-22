package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselCandidate
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselEligibilityResolver
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.CarouselStyle.LoopBehavior
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile.ProductTileVariant
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * SDUI build helpers for layout recommendation surfaces (carousel + tiles). Orchestration stays in
 * [LayoutRecommendationSectionFetcher]; this class holds reusable construction only.
 */
@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class LayoutRecommendationsHelper @Inject constructor(
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val slateEligibilityResolver: SlateCarouselEligibilityResolver,
    private val sessionDataProvider: SessionDataProvider,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val findSimilarTilePostProcessor: FindSimilarTilePostProcessor,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) {

    data class DiscoveryCarousel(
        val carouselComponent: CarouselComponent,
        val settingName: String?,
    )

    fun buildDiscoveryCarousel(
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
        title: String,
        urlFactory: UrlFactory,
    ): DiscoveryCarousel {
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp ?: false
        val sessionData = sessionDataProvider.get()
        val renderableTileAdaptor = sessionData?.let { data ->
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = data,
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        }

        val tiles = findSimilarTilePostProcessor.buildTilesWithVisualOverwhelmHide(
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = renderableTileAdaptor),
            hasFindSimilar = leanProductTiles.any { it.findSimilarProductsMetadata != null },
        ) { tileRendering ->
            SDUIProductTileFactory.buildTiles(
                leanProductTiles = leanProductTiles,
                isMobileApp = isMobileApp,
                variant = ProductTileVariant.DISCOVERY_TILE,
                brandSource = SDUIProductTileFactory.TileBrandSource.MultipleBrands(brandsByToken),
                urlFactory = urlFactory,
                navigationResolver = sduiNavigationLinkResolver,
                skipTileOnMissingBrand = true,
                tileRendering = tileRendering,
            )
        }

        val style = SDUICarouselComponentFactory.STANDARD_PRODUCT_CAROUSEL_STYLE.copy(
            tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Unset,
            loopBehavior = LoopBehavior.NO_LOOP,
        )

        val slateConfiguration = slateEligibilityResolver.resolve(
            candidate = SlateCarouselCandidate(style = style, title = title),
            retailerSession = { RetailerSessionData.fromSessionData(sessionData) },
            setting = SDUI_SLATE_CAROUSEL_261006,
        )
        val slate = slateConfiguration.slate
        val carouselComponent = if (slate != null) {
            SDUICarouselComponentFactory.buildSlateCarousel(
                header = SDUICarouselComponentFactory.SlateHeaderSpec(title = title),
                itemsPerView = slate.sizing.itemsPerView,
                peekNextPercent = slate.sizing.peekNextPercent,
                tiles = tiles,
            )
        } else {
            SDUICarouselComponentFactory.buildCarousel(
                style = style,
                tiles = tiles,
                includeSDUITextSiblings = sduiTextSiblingDualWriter.isEnabled(),
                text = SDUICarouselComponentFactory.TextSpec(
                    title = SDUITextFactory.createSDUIText(content = title, type = TextStyleType.PAGE_HEADER),
                ),
            )
        }
        return DiscoveryCarousel(carouselComponent = carouselComponent, settingName = slateConfiguration.settingName)
    }
}
