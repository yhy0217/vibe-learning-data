package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.QuickAddProductTile
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class TileBatchTest {
    private val brand = LeanProductTile.Brand(token = "b_1", name = "Brand")
    private val quickAddProductTile = QuickAddProductTile()
    private val leanProductTile = LeanProductTile(
        product = LeanProductTile.LeanProduct(
            token = "p_1",
            brandToken = "b_1",
            impressionId = "impression_1",
        ),
        caseSizeText = "Case of 6",
    )

    @Test
    fun `buildFromProductTileData enriches tiles with brand and quick add tile`() {
        val tile = ProductTileData(
            product = ProductTileData.Product(token = "p_1", brandToken = "b_1", impressionId = "impression_1"),
        )

        val batch = buildFromProductTileData(mapOf("impression_1" to tile))

        assertThat(batch.enrichedProductTilesByImpressionId).containsOnly(
            entry(
                "impression_1",
                EnrichedProductTile(productTile = tile, brand = brand, quickAddProductTile = quickAddProductTile),
            ),
        )
    }

    @Test
    fun `buildFromProductTileData leaves brand and quick add tile empty when none match`() {
        val tile = ProductTileData(
            product = ProductTileData.Product(token = "p_unknown", brandToken = "b_unknown"),
        )

        val batch = buildFromProductTileData(mapOf("impression_1" to tile))

        assertThat(batch.enrichedProductTilesByImpressionId).containsOnly(
            entry("impression_1", EnrichedProductTile(productTile = tile, brand = null, quickAddProductTile = null)),
        )
    }

    @Test
    fun `build from lean product tiles matches buildFromProductTileData`() {
        val fromLean = TileBatch.build(
            leanProductTilesByImpressionId = mapOf("impression_1" to leanProductTile),
            leanProductTileBrands = mapOf("b_1" to brand),
            quickAddProductTilesByToken = mapOf("p_1" to quickAddProductTile),
            brandTilesByToken = mapOf(),
            layoutBrandsByToken = mapOf(),
            brandReviewSummaries = mapOf(),
            insightTilesByToken = mapOf(),
            flashSaleTilesByToken = mapOf(),
            categoryTilesMap = mapOf(),
            imageFanTilesMap = mapOf(),
        )

        val fromProductTileData = buildFromProductTileData(
            mapOf("impression_1" to leanProductTile.toProductTileData()),
        )

        assertThat(fromLean.enrichedProductTilesByImpressionId)
            .isEqualTo(fromProductTileData.enrichedProductTilesByImpressionId)
    }

    private fun buildFromProductTileData(productTileDataByImpressionId: Map<String, ProductTileData>): TileBatch {
        return TileBatch.buildFromProductTileData(
            productTileDataByImpressionId = productTileDataByImpressionId,
            leanProductTileBrands = mapOf("b_1" to brand),
            quickAddProductTilesByToken = mapOf("p_1" to quickAddProductTile),
            brandTilesByToken = mapOf(),
            layoutBrandsByToken = mapOf(),
            brandReviewSummaries = mapOf(),
            insightTilesByToken = mapOf(),
            flashSaleTilesByToken = mapOf(),
            categoryTilesMap = mapOf(),
            imageFanTilesMap = mapOf(),
        )
    }
}
