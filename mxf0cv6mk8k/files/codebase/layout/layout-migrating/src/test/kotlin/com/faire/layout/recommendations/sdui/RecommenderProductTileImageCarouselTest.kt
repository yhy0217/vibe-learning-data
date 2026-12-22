package com.faire.layout.recommendations.sdui

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentData
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ASSIGNED_PRODUCT_TOKEN = "p_assigned"

/**
 * Covers where [RecommenderProductTileImageCarousel] lands the experiment assignment once tiles are built;
 * [com.faire.layout.product_page.ProductPageMiniShopMoreFromBrandSduiProducerRecommenderTest] covers the
 * carousel through a real recommender.
 *
 * Every case builds fewer tiles than there were lean tiles, dropping the one the experiment indexed past, so
 * the assigned product's position in the built list and its `tilePosition` both differ from the lean index the
 * experiment holds. Matching on either of those would put the assignment on the wrong tile.
 */
@TagProductArea(ProductArea.SDUI)
internal class RecommenderProductTileImageCarouselTest {
    private val leanProductTokens = listOf("p_dropped_while_building", "p_kept", ASSIGNED_PRODUCT_TOKEN)
    private val builtProductTokens = listOf("p_kept", ASSIGNED_PRODUCT_TOKEN)

    @Test
    fun `applyOnViewActions assigns the experiment on the tile holding the first carousel product`() {
        val tiles = carousel().applyOnViewActions(builtTiles())

        assertThat(tiles.map { it.carouselAssignments() }).containsExactly(0, 1)
    }

    @Test
    fun `applyOnViewActions keeps the actions a tile already carries`() {
        val tiles = carousel().applyOnViewActions(builtTiles())

        val reapplied = carousel().applyOnViewActions(tiles)

        assertThat(reapplied).isEqualTo(tiles)
    }

    @Test
    fun `applyOnViewActions leaves every tile alone when no product could show a carousel`() {
        val tiles = builtTiles()

        assertThat(carousel(assignedProductToken = null).applyOnViewActions(tiles)).isEqualTo(tiles)
    }

    private fun carousel(
        assignedProductToken: String? = ASSIGNED_PRODUCT_TOKEN,
    ): RecommenderProductTileImageCarousel = RecommenderProductTileImageCarousel(
        experiment = ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = true,
            firstCarouselTileIndex = leanProductTokens.indexOf(ASSIGNED_PRODUCT_TOKEN),
            showHintOnFirstTile = false,
        ),
        assignedProductToken = assignedProductToken,
        isMobileApp = false,
    )

    private fun builtTiles(): List<Tile> = builtProductTokens.mapIndexed { index, productToken ->
        Tile(loggingData = TileLoggingData(instanceIdentifier = productToken, tilePosition = index))
    }

    private fun Tile.carouselAssignments(): Int =
        onView.count { it.assignSetting?.settingName == MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name }
}
