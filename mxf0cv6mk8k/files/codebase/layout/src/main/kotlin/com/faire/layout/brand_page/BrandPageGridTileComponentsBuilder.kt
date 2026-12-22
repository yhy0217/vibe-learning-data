package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.brand_page.producers.BrandPageGridProductContainerResolver
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.Component
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile.ProductTileVariant
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageGridTileComponentsBuilder @Inject constructor(
    private val productTileComponentsBuilder: ProductTileComponentsBuilder,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) {
    fun buildTiles(
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
        settingsToAssignOnFirstProductView: Set<String>,
        isImageCarouselEnabled: Boolean,
        pageNumber: Long,
        pageSize: Long,
        requestInformation: RequestInformation,
        sessionData: SessionData,
        urlFactory: UrlFactory,
        requestId: String,
        surface: GetBrandPageSDUIFilteredComponentsRequest.Surface?,
        clientSize: GetBrandPageSDUIRefinementsRequest.ClientSize?,
        impressionPath: String?,
        brandPageSearchContext: BrandPageSearchContext? = null,
    ): List<Component> {
        val gridContainer = BrandPageGridProductContainerResolver.resolve(surface)
        // On the apps, a tile's PDP link is built here, so the brand page search has to ride on it for the
        // next PDP to show "Continue your search". Web builds its own links from the brand page URL.
        val primaryNavigationContext = brandPageSearchContext?.let {
            SDUIProductTileFactory.PdpReferenceContext(referenceRequestId = requestId, brandPageSearchContext = it)
        }
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
        )
        return BrandPageInfiniteScrollAssignmentResolver.assignOnAssignmentTile(
            components = productTileComponentsBuilder.buildProductTileComponents(
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = renderableTileAdaptor),
                leanProductTiles = leanProductTiles,
                brandsByToken = brandsByToken,
                numTilesRequiredForInteractivity = productTileComponentsBuilder.getNumTilesRequiredForInteractivity(
                    requestInformation = requestInformation,
                ),
                settingsToAssignOnFirstProductView = settingsToAssignOnFirstProductView,
                requestId = requestId,
                urlFactory = urlFactory,
                container = gridContainer.productSurfaceContainer,
                startIndex = ((pageNumber - 1) * pageSize).toInt(),
                isFirstPage = pageNumber == 1L,
                isImageCarouselEnabled = isImageCarouselEnabled,
                variant = ProductTileVariant.EVALUATE_TILE,
                productBatchViewEventName = BrandPageGridTileLoggingEvents.PRODUCTS_BATCH_VIEW,
                impressionPath = impressionPath,
                primaryNavigationContext = primaryNavigationContext,
            ),
            pageNumber = pageNumber,
            pageSize = pageSize,
            isMobileWeb = clientSize == GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE &&
                !requestInformation.isMobileApp,
        )
    }
}
