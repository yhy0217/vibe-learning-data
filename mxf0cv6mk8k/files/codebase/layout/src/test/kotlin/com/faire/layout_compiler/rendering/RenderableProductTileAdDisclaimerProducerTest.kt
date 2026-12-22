package com.faire.layout_compiler.rendering

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val CONTAINER_KEY = ContainerKey("Recommender")
private val OTHER_CONTAINER_KEY = ContainerKey("OtherRecommender")

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RenderableProductTileAdDisclaimerProducerTest {
    private val producer = RenderableProductTileAdDisclaimerProducer()

    @Test
    fun `produces - emits an ad disclaimer only for promoted products, keyed by impression id`() {
        val candidates = listOf(candidate("a", isPromoted = true), candidate("b", isPromoted = false))

        val tiles = mapOf(CONTAINER_KEY to candidates)

        val result = producer.produces(containers = TestContainers.forTiles(tiles), tiles = tiles)

        val disclaimers = result.getValue(CONTAINER_KEY)
        assertThat(disclaimers).hasSize(2)
        assertThat(disclaimers.getValue("imp_a")).isNotNull()
        assertThat(disclaimers.getValue("imp_b")).isNull()
    }

    @Test
    fun `produces - emits a null disclaimer for every tile across containers when none are promoted`() {
        val tiles = mapOf(
            CONTAINER_KEY to listOf(candidate("a", isPromoted = false), candidate("b", isPromoted = false)),
            OTHER_CONTAINER_KEY to listOf(
                candidate("c", isPromoted = false),
                candidate("d", isPromoted = false),
                candidate("e", isPromoted = false),
            ),
        )

        val result = producer.produces(containers = TestContainers.forTiles(tiles), tiles = tiles)

        assertThat(result.keys).containsExactlyInAnyOrder(CONTAINER_KEY, OTHER_CONTAINER_KEY)
        assertThat(result.getValue(CONTAINER_KEY).values).hasSize(2).containsOnlyNulls()
        assertThat(result.getValue(OTHER_CONTAINER_KEY).values).hasSize(3).containsOnlyNulls()
    }

    @Test
    fun `produces - returns no ad disclaimers when there are no containers`() {
        assertThat(producer.produces(containers = mapOf(), tiles = mapOf())).isEmpty()
    }

    private fun candidate(token: String, isPromoted: Boolean): ProductTileData {
        return ProductTileData(product = ProductTileData.Product(token = token, impressionId = "imp_$token", isPromoted = isPromoted))
    }
}
