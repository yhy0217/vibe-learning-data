package com.faire.layout_compiler.rendering

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.badges.Badge
import com.faire.proto.badges.Badge.BadgeType.FAIRE_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.NEW_BADGE
import com.faire.proto.badges.BadgeList
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

private val FIRST_KEY = ContainerKey("FirstRecommender")
private val SECOND_KEY = ContainerKey("SecondRecommender")

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileLoggingDataProducerTest {
    private val producer = ProductTileLoggingDataProducer()

    @Test
    fun `produces - every badge in each tile's badge list has logging data, keyed by impression id`() {
        val tiles = mapOf(FIRST_KEY to listOf(tile("imp_1"), tile("imp_2")))

        val result = producer.produces(
            containers = TestContainers.forTiles(tiles),
            tiles = tiles,
            badgeLists = mapOf(
                FIRST_KEY to mapOf(
                    "imp_1" to BadgeList(
                        badges = listOf(
                            Badge(type = NEW_BADGE, priority = 2, displayToUser = true, xpSettings = listOf("XP")),
                            Badge(type = FAIRE_BESTSELLER, priority = 1, displayToUser = false),
                        ),
                    ),
                    "imp_2" to null,
                ),
            ),
        )

        assertThat(result).isEqualTo(
            mapOf(
                FIRST_KEY to mapOf(
                    "imp_1" to ProductTileData.LoggingData(
                        badges = listOf(
                            ProductTileData.LoggedBadge(priority = 2, type = NEW_BADGE, displayToUser = true),
                            ProductTileData.LoggedBadge(priority = 1, type = FAIRE_BESTSELLER, displayToUser = false),
                        ),
                    ),
                    "imp_2" to ProductTileData.LoggingData(),
                ),
            ),
        )
    }

    @Test
    fun `produces - creates empty logging data for every tile in a container without badge lists`() {
        val tiles = mapOf(
            FIRST_KEY to listOf(tile("imp_1"), tile("imp_2")),
            SECOND_KEY to listOf(tile("imp_3")),
        )

        val result = producer.produces(
            containers = TestContainers.forTiles(tiles),
            tiles = tiles,
            badgeLists = mapOf(SECOND_KEY to mapOf("imp_3" to BadgeList())),
        )

        assertThat(result).isEqualTo(
            mapOf(
                FIRST_KEY to mapOf("imp_1" to ProductTileData.LoggingData(), "imp_2" to ProductTileData.LoggingData()),
                SECOND_KEY to mapOf("imp_3" to ProductTileData.LoggingData()),
            ),
        )
    }

    @Test
    fun `produces - creates empty logging data for tiles missing from the container's badge lists`() {
        val tiles = mapOf(FIRST_KEY to listOf(tile("imp_1"), tile("imp_2")))

        val result = producer.produces(
            containers = TestContainers.forTiles(tiles),
            tiles = tiles,
            badgeLists = mapOf(
                FIRST_KEY to mapOf("imp_1" to BadgeList(badges = listOf(Badge(type = NEW_BADGE, displayToUser = true)))),
            ),
        )

        assertThat(result.getValue(FIRST_KEY).mapValues { (_, loggingData) -> loggingData.badges.map { it.type } })
            .containsExactly(entry("imp_1", listOf(NEW_BADGE)), entry("imp_2", listOf()))
    }

    private fun tile(impressionId: String): ProductTileData {
        return ProductTileData(product = ProductTileData.Product(impressionId = impressionId))
    }
}
