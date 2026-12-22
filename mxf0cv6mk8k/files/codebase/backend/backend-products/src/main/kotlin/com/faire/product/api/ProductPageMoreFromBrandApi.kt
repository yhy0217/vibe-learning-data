package com.faire.product.api

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.DarkReads
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.migrating.LayoutPageServiceCaller
import com.faire.layout.product_tiles.presentation.ProductImageAltText
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.ProductQueries
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_MORE_FROM_BRAND_261203
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageMoreFromBrandWithLeanResponse
import com.faire.proto.data.Tile
import com.faire.proto.data.UserRole
import com.faire.search.searcher.morefrombrand.MoreFromBrandRealTimeCompositeSearcher
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.GET
import javax.ws.rs.Path
import javax.ws.rs.PathParam
import javax.ws.rs.Produces
import javax.ws.rs.QueryParam
import javax.ws.rs.core.MediaType

@Singleton
@Path("/api/v2/product/{product_token}/more-from-brand")
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMoreFromBrandApi @Inject constructor(
    private val transactor: Transactor,
    private val layoutServiceCaller: LayoutPageServiceCaller,
    private val sessionDataProvider: SessionDataProvider,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) {
    @GET
    @Produces(MediaType.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(priority = Priority.LOW)
    @TagProductArea(ProductArea.PRODUCT_PAGE)
    @DarkReads
    fun getProductPageMoreFromBrand(
        @PathParam("product_token") productToken: Token<PRODUCT>,
        @QueryParam("max_results") maxResults: Int?,
        @QueryParam("referring_product_based_collection_token") productCollectionToken: Token<PRODUCT_BASED_COLLECTION>?,
    ): ProductPageMoreFromBrandWithLeanResponse {
        if ((maxResults ?: 0) > MoreFromBrandRealTimeCompositeSearcher.ABSOLUTE_MAX_RESULTS) {
            throw badRequest("Max results too high")
        }
        transactor.callReplicaReadOnly { session ->
            if (!ProductQueries.existsWithToken(session, productToken)) {
                throw notFound(entityToken = productToken, message = "No Product found with token of $productToken")
            }
        }

        val normalizedRequest = ProductPageLayoutRequest(
            productToken = productToken.id,
            maxResultsForGrid = maxResults,
            referringProductBasedCollectionToken = productCollectionToken?.id,
        )

        return withRenderableProductTiles(layoutServiceCaller.getProductPageMoreFromBrand(normalizedRequest))
    }

    private fun withRenderableProductTiles(
        response: ProductPageMoreFromBrandWithLeanResponse,
    ): ProductPageMoreFromBrandWithLeanResponse {
        val sessionData = sessionDataProvider.get() ?: return response
        if (response.productTiles.isEmpty()) return response
        val adaptor = renderableTileAdaptorResolver.getSessionRenderableTileAdaptorOrNull(
            sessionData = sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_MORE_FROM_BRAND_261203,
        ) ?: return response

        val context = RenderableProductTileAdaptorContext(
            isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true,
            variant = Tile.ProductTileVariant.EVALUATE_TILE,
            responsiveVariant = null,
            brand = null,
            imageAltText = response.brandInfo?.brandName?.takeIf { it.isNotBlank() }
                ?.let { ProductImageAltText.SingleBrand(it) }
                ?: ProductImageAltText.ImageOrProductName,
        )
        val showVerticalImagery = response.showVerticalImagery == true
        val renderableTiles = response.productTiles.map { tile ->
            adaptor.adapt(
                productTile = tile.toProductTileData(showVerticalImagery = showVerticalImagery),
                context = context,
            ) ?: return response
        }
        return response.copy(productTiles = listOf(), renderableProductTiles = renderableTiles)
    }
}
