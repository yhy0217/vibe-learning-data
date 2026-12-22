package com.faire.layout.discover_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout.OnClickEventNames
import com.faire.layout.product_tiles.presentation.LoggedOutRenderableProductTileAdaptorTestFactory
import com.faire.layout.product_tiles.presentation.LoggedOutRenderableProductTilesTestFactory
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.product_tiles.ProductTileSetting.RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductWithBrandTile
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_TOKEN = "b_brand"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutDiscoverLayoutRenderableProductTilesTest {
    private val sessionData = mockk<SessionData>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val layoutRenderableProductTiles = LoggedOutDiscoverLayoutRenderableProductTiles(
        loggedOutRenderableProductTiles = LoggedOutRenderableProductTilesTestFactory.create(renderableTileAdaptorResolver),
    )

    @BeforeEach
    fun setUp() {
        every {
            renderableTileAdaptorResolver.getLoggedOutRenderableTileAdaptorOrNull(
                sessionData = sessionData,
                setting = RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201,
            )
        } returns LoggedOutRenderableProductTileAdaptorTestFactory.create()
    }

    @Test
    fun `replaces the lean tiles on the brand-query grid and the featured carousel`() {
        val elements = listOf(
            brandQueryGrid("p_grid_1", "p_grid_2"),
            featuredCarousel("p_featured_1", "p_featured_2"),
        )

        val result = layoutRenderableProductTiles.withRenderableProductTiles(elements, sessionData)
        val grid = result[0]
        val carousel = result[1]

        assertThat(result).hasSize(elements.size)
        assertThat(grid.renderableItemTiles().map { it.metadata!!.productToken }).containsExactly("p_grid_1", "p_grid_2")
        assertThat(grid.renderableItemTiles().map { it.brandInfo?.brandToken }).containsOnly(BRAND_TOKEN)
        assertThat(grid.brandsByToken).containsOnlyKeys(BRAND_TOKEN)
        assertThat(carousel.renderableItemTiles().map { it.metadata!!.productToken })
            .containsExactly("p_featured_1", "p_featured_2")
        assertThat(carousel.renderableItemTiles().map { it.brandInfo?.brandToken }).containsOnly(BRAND_TOKEN)
    }

    @Test
    fun `returns every element unchanged without reading the experiment when any tile has no product token`() {
        val elements = listOf(
            featuredCarousel("p_featured_1"),
            brandQueryGrid("p_grid_1", null),
        )

        val result = layoutRenderableProductTiles.withRenderableProductTiles(elements, sessionData)

        assertThat(result).isEqualTo(elements)
        verify(exactly = 0) { renderableTileAdaptorResolver.getLoggedOutRenderableTileAdaptorOrNull(any(), any()) }
    }

    @Test
    fun `returns elements unchanged when the session gets no adapter`() {
        every { renderableTileAdaptorResolver.getLoggedOutRenderableTileAdaptorOrNull(any(), any()) } returns null
        val elements = listOf(brandQueryGrid("p_grid_1"), featuredCarousel("p_featured_1"))

        val result = layoutRenderableProductTiles.withRenderableProductTiles(elements, sessionData)

        assertThat(result).isEqualTo(elements)
    }

    @Test
    fun `does not resolve the experiment when no element has tiles to adapt`() {
        val elements = listOf(
            brandQueryGrid(),
            LayoutElement(type = LayoutElement.Type.MARKETING_BANNER),
        )

        val result = layoutRenderableProductTiles.withRenderableProductTiles(elements, sessionData)

        assertThat(result).isEqualTo(elements)
        verify(exactly = 0) { renderableTileAdaptorResolver.getLoggedOutRenderableTileAdaptorOrNull(any(), any()) }
    }

    @Test
    fun `converts the top-reviewed-brand grid by data type and leaves other elements unchanged`() {
        val banner = LayoutElement(type = LayoutElement.Type.MARKETING_BANNER, mainText = "Banner")
        val topReviewedBrandGrid = LayoutElement(
            type = LayoutElement.Type.PRODUCT_TILE_GRID,
            onClickEventName = OnClickEventNames.DISCOVER_PAGE_TOP_REVIEWED_BRAND_CAROUSEL,
            layoutElementData = listOf(LayoutElementData(leanProductTile = tile("p_top_1"))),
            brandsByToken = mapOf(BRAND_TOKEN to brand()),
        )

        val result = layoutRenderableProductTiles.withRenderableProductTiles(
            listOf(banner, topReviewedBrandGrid, brandQueryGrid("p_grid_1")),
            sessionData,
        )

        assertThat(result[0]).isEqualTo(banner)
        assertThat(result[1].renderableItemTiles().map { it.metadata!!.productToken }).containsExactly("p_top_1")
        assertThat(result[1].renderableItemTiles().single().brandInfo?.brandToken).isEqualTo(BRAND_TOKEN)
        assertThat(result[1].brandsByToken).containsOnlyKeys(BRAND_TOKEN)
        assertThat(result[2].renderableItemTiles().map { it.metadata!!.productToken }).containsExactly("p_grid_1")
    }

    @Test
    fun `adapts featured tiles that have no brand without brand info`() {
        val carousel = LayoutElement(
            type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
            layoutElementData = listOf(
                LayoutElementData(leanProductWithBrandTile = LeanProductWithBrandTile(product = tile("p_featured_1"))),
            ),
        )

        val result = layoutRenderableProductTiles.withRenderableProductTiles(listOf(carousel), sessionData).single()

        assertThat(result.renderableItemTiles().map { it.metadata!!.productToken }).containsExactly("p_featured_1")
        assertThat(result.renderableItemTiles().single().brandInfo?.brandToken).isNull()
    }

    @Test
    fun `adds renderable tiles to every filtered section grid`() {
        val response = DiscoverPageFilteredSectionsResponse(
            filteredProductGrids = listOf(filteredGrid("p_1", "p_2"), filteredGrid("p_3")),
        )

        val result = layoutRenderableProductTiles.withRenderableProductTiles(response, sessionData)

        assertThat(result.filteredProductGrids.map { grid -> grid.renderableProductTiles.map { it.metadata!!.productToken } })
            .containsExactly(listOf("p_1", "p_2"), listOf("p_3"))
    }

    @Test
    fun `returns filtered sections unchanged without reading the experiment when any tile has no product token`() {
        val response = DiscoverPageFilteredSectionsResponse(
            filteredProductGrids = listOf(filteredGrid("p_1"), filteredGrid(null)),
        )

        val result = layoutRenderableProductTiles.withRenderableProductTiles(response, sessionData)

        assertThat(result).isEqualTo(response)
        verify(exactly = 0) { renderableTileAdaptorResolver.getLoggedOutRenderableTileAdaptorOrNull(any(), any()) }
    }

    @Test
    fun `adds renderable tiles to search tiles`() {
        val response = GetSearchPageProductTilesResponse(
            productTiles = listOf(tile("p_1"), tile("p_2")),
            brandsByToken = mapOf(BRAND_TOKEN to brand()),
        )

        val result = layoutRenderableProductTiles.withRenderableProductTiles(response, sessionData)

        assertThat(result.renderableProductTiles.map { it.metadata!!.productToken }).containsExactly("p_1", "p_2")
        assertThat(result.renderableProductTiles.map { it.brandInfo?.brandToken }).containsOnly(BRAND_TOKEN)
    }

    @Test
    fun `adds portrait renderable tiles to search tiles that show vertical imagery`() {
        val response = GetSearchPageProductTilesResponse(
            productTiles = listOf(tile("p_1").copy(bestImage = Image(url = "https://cdn.faire.com/p_1.jpg"))),
            shouldShowVerticalImagery = true,
        )

        val result = layoutRenderableProductTiles.withRenderableProductTiles(response, sessionData)

        assertThat(result.renderableProductTiles.single().media!!.aspectRatio)
            .isEqualTo(RenderableProductTileMediaSection.MediaAspectRatio.PORTRAIT)
    }

    @Test
    fun `returns search tiles unchanged without reading the experiment when any tile has no product token`() {
        val response = GetSearchPageProductTilesResponse(productTiles = listOf(tile("p_1"), tile(null)))

        val result = layoutRenderableProductTiles.withRenderableProductTiles(response, sessionData)

        assertThat(result).isEqualTo(response)
        verify(exactly = 0) { renderableTileAdaptorResolver.getLoggedOutRenderableTileAdaptorOrNull(any(), any()) }
    }

    private fun filteredGrid(vararg productTokens: String?): DiscoverPageFilteredSectionsResponse.FilteredProductGrid {
        return DiscoverPageFilteredSectionsResponse.FilteredProductGrid(
            productTiles = productTokens.map { tile(it) },
            brandByToken = mapOf(BRAND_TOKEN to brand()),
        )
    }

    private fun brandQueryGrid(vararg productTokens: String?): LayoutElement {
        return LayoutElement(
            type = LayoutElement.Type.PRODUCT_TILE_GRID,
            onClickEventName = OnClickEventNames.DISCOVER_PAGE_BRAND_CAROUSEL,
            layoutElementData = productTokens.map { LayoutElementData(leanProductTile = tile(it)) },
            brandsByToken = mapOf(BRAND_TOKEN to brand()),
        )
    }

    private fun featuredCarousel(vararg productTokens: String): LayoutElement {
        return LayoutElement(
            type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
            layoutElementData = productTokens.map {
                LayoutElementData(leanProductWithBrandTile = LeanProductWithBrandTile(product = tile(it), brand = brand()))
            },
        )
    }

    private fun LayoutElement.renderableItemTiles(): List<RenderableProductTile> {
        assertThat(layoutElementData).isNotEmpty().allSatisfy { assertThat(it.renderableProductTile).isNotNull() }
        return layoutElementData.mapNotNull { it.renderableProductTile }
    }

    private fun tile(productToken: String?): LeanProductTile {
        return LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = productToken,
                name = "Product",
                brandToken = BRAND_TOKEN,
            ),
        )
    }

    private fun brand(): LeanProductTile.Brand {
        return LeanProductTile.Brand(token = BRAND_TOKEN, name = "Brand")
    }
}
