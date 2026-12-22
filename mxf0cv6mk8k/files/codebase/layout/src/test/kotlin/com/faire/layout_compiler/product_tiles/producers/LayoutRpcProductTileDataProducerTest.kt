package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutRpcProductTileDataProducerTest {
    private val producer = LayoutRpcProductTileDataProducer()

    @Test
    fun `converts lean product tiles to product tile data per scope`() {
        val result = producer.produce(
            leanProductTilesByRenderingConfig = mapOf(
                LegacyRenderingConfig.DISCOVER to listOf(
                    LeanProductTile(
                        product = LeanProductTile.LeanProduct(token = "p_1", brandToken = "b_1"),
                        badgeList = BadgeList(badges = listOf(Badge(type = Badge.BadgeType.NEW_BADGE, displayToUser = true))),
                    ),
                    LeanProductTile(product = LeanProductTile.LeanProduct(token = "p_2")),
                ),
                LegacyRenderingConfig.DISCOVER_NEW_ARRIVALS_FOCUS to listOf(),
            ),
        )

        assertThat(result).isEqualTo(
            mapOf(
                LegacyRenderingConfig.DISCOVER to listOf(
                    ProductTileData(
                        product = ProductTileData.Product(token = "p_1", brandToken = "b_1"),
                        badgeList = ProductTileData.BadgeList(
                            badges = listOf(ProductTileData.Badge(type = Badge.BadgeType.NEW_BADGE, displayToUser = true)),
                        ),
                    ),
                    ProductTileData(product = ProductTileData.Product(token = "p_2")),
                ),
                LegacyRenderingConfig.DISCOVER_NEW_ARRIVALS_FOCUS to listOf(),
            ),
        )
    }
}
