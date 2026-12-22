package com.faire.layout.discover_page

import com.faire.core.session.SessionData
import com.faire.layout.product_tiles.presentation.LoggedOutRenderableProductTiles
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LeanProductTile
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Adds renderable product tiles to logged-out Discover responses: the layout, filtered sections and search tiles.
 * In the layout, each `leanProductTile` and `leanProductWithBrandTile` item is replaced. Either every tile of a
 * response gets a renderable tile or the response is returned unchanged.
 */
@Singleton
internal class LoggedOutDiscoverLayoutRenderableProductTiles @Inject constructor(
    private val loggedOutRenderableProductTiles: LoggedOutRenderableProductTiles,
) {
    fun withRenderableProductTiles(
        layoutElements: List<LayoutElement>,
        sessionData: SessionData,
    ): List<LayoutElement> {
        val adapter = resolveOrNull(
            sessionData = sessionData,
            tiles = layoutElements.flatMap { element -> element.layoutElementData.mapNotNull { it.leanTileOrNull() } },
        ) ?: return layoutElements
        return layoutElements.map { element ->
            adapter.adaptElementOrNull(element) ?: return layoutElements
        }
    }

    fun withRenderableProductTiles(
        response: DiscoverPageFilteredSectionsResponse,
        sessionData: SessionData,
    ): DiscoverPageFilteredSectionsResponse {
        val adapter = resolveOrNull(
            sessionData = sessionData,
            tiles = response.filteredProductGrids.flatMap { it.productTiles },
        ) ?: return response
        val grids = response.filteredProductGrids.map { grid ->
            val renderableProductTiles = adapter.adaptAllOrNull(
                tiles = grid.productTiles,
                brandsByToken = grid.brandByToken,
                showVerticalImagery = false,
            ) ?: return response
            grid.copy(renderableProductTiles = renderableProductTiles)
        }
        return response.copy(filteredProductGrids = grids)
    }

    fun withRenderableProductTiles(
        response: GetSearchPageProductTilesResponse,
        sessionData: SessionData,
    ): GetSearchPageProductTilesResponse {
        val adapter = resolveOrNull(sessionData = sessionData, tiles = response.productTiles) ?: return response
        val renderableProductTiles = adapter.adaptAllOrNull(
            tiles = response.productTiles,
            brandsByToken = response.brandsByToken,
            showVerticalImagery = response.shouldShowVerticalImagery == true,
        ) ?: return response
        return response.copy(renderableProductTiles = renderableProductTiles)
    }

    private fun resolveOrNull(
        sessionData: SessionData,
        tiles: List<LeanProductTile>,
    ): LoggedOutRenderableProductTiles.Adapter? {
        return loggedOutRenderableProductTiles.resolveOrNull(
            sessionData = sessionData,
            setting = ProductTileSetting.RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201,
            tiles = tiles,
        )
    }

    private fun LayoutElementData.leanTileOrNull(): LeanProductTile? {
        return leanProductTile ?: leanProductWithBrandTile?.product
    }

    private fun LoggedOutRenderableProductTiles.Adapter.adaptElementOrNull(
        element: LayoutElement,
    ): LayoutElement? {
        val layoutElementData = element.layoutElementData.map { data ->
            val leanTile = data.leanProductTile
            val productWithBrand = data.leanProductWithBrandTile?.product
            val renderableTile = when {
                leanTile != null -> adaptOrNull(
                    tile = leanTile,
                    brand = element.brandsByToken[leanTile.product?.brandToken],
                    showVerticalImagery = element.showVerticalImagery == true,
                )
                productWithBrand != null -> adaptOrNull(
                    tile = productWithBrand,
                    brand = data.leanProductWithBrandTile?.brand,
                    showVerticalImagery = false,
                )
                else -> return@map data
            } ?: return null
            LayoutElementData(renderableProductTile = renderableTile)
        }
        return element.copy(layoutElementData = layoutElementData)
    }
}
