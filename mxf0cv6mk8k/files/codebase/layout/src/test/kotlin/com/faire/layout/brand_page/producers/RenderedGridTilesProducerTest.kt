package com.faire.layout.brand_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductTileServiceResults
import com.faire.proto.data.Component
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class RenderedGridTilesProducerTest {
    private val producer = RenderedGridTilesProducer()

    @Test
    fun `returns only tiles whose product tokens appear in rendered components`() {
        val tile1 = LeanProductTile(product = LeanProductTile.LeanProduct(token = "p1"))
        val tile2 = LeanProductTile(product = LeanProductTile.LeanProduct(token = "p2"))
        val tile3 = LeanProductTile(product = LeanProductTile.LeanProduct(token = "p3"))
        val productTileResults = ProductTileServiceResults(
            productTiles = listOf(tile1, tile2, tile3),
            brands = mapOf(),
        )
        val tileComponents = listOf(tileComponent("p1"), tileComponent("p2"))

        val result = producer.produces(
            tileComponents = tileComponents,
            productTileResults = productTileResults,
        )

        assertThat(result.renderedTiles).containsExactly(tile1, tile2)
        assertThat(result.renderedProductTokens).containsExactly("p1", "p2")
    }

    @Test
    fun `empty tile components yields empty rendered tiles and tokens`() {
        val tile = LeanProductTile(product = LeanProductTile.LeanProduct(token = "p1"))
        val productTileResults = ProductTileServiceResults(
            productTiles = listOf(tile),
            brands = mapOf(),
        )

        val result = producer.produces(
            tileComponents = listOf(),
            productTileResults = productTileResults,
        )

        assertThat(result.renderedTiles).isEmpty()
        assertThat(result.renderedProductTokens).isEmpty()
    }

    private fun tileComponent(productToken: String): Component {
        return Component(
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(loggingData = TileLoggingData(instanceIdentifier = productToken)),
            ),
        )
    }
}
