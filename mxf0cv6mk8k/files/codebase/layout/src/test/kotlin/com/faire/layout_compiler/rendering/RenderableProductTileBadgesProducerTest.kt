package com.faire.layout_compiler.rendering

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.DebugBadgesVisibilityResolver
import com.faire.proto.badges.Badge
import com.faire.proto.badges.Badge.BadgeType.FAIRE_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.NEW_BADGE
import com.faire.proto.badges.BadgeList
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

private val FIRST_KEY = ContainerKey("FirstRecommender")
private val SECOND_KEY = ContainerKey("SecondRecommender")
private val MIXED_BADGES = BadgeList(
    badges = listOf(
        Badge(type = NEW_BADGE, displayToUser = true),
        Badge(type = FAIRE_BESTSELLER, displayToUser = false),
    ),
)

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RenderableProductTileBadgesProducerTest {
    private val sessionData = mockk<SessionData>()
    private val debugBadgesVisibilityResolver = mockk<DebugBadgesVisibilityResolver> {
        every { shouldShowDebugBadges(sessionData) } returns false
    }
    private val producer = RenderableProductTileBadgesProducer(debugBadgesVisibilityResolver)

    @Test
    fun `produces - renders each tile's displayed badge keyed by impression id`() {
        val tiles = mapOf(FIRST_KEY to listOf(tile("imp_1"), tile("imp_2"), tile("imp_3")))

        val result = producer.produces(
            containers = TestContainers.forTiles(tiles),
            tiles = tiles,
            badgeLists = mapOf(FIRST_KEY to mapOf("imp_1" to MIXED_BADGES, "imp_2" to BadgeList(), "imp_3" to null)),
            sessionData = Result.success(sessionData),
        )

        val sections = result.getValue(FIRST_KEY)
        assertThat(sections.getValue("imp_1")!!.badges.map { it.analyticsString }).containsExactly(NEW_BADGE.name)
        assertThat(sections).contains(entry("imp_2", null), entry("imp_3", null))
    }

    @Test
    fun `produces - renders only visible badges when session data is unavailable`() {
        val tiles = mapOf(FIRST_KEY to listOf(tile("imp_1")))
        val result = producer.produces(
            containers = TestContainers.forTiles(tiles),
            tiles = tiles,
            badgeLists = mapOf(FIRST_KEY to mapOf("imp_1" to MIXED_BADGES)),
            sessionData = Result.failure(IllegalStateException("Session unavailable")),
        )

        assertThat(result.getValue(FIRST_KEY).getValue("imp_1")!!.badges.map { it.analyticsString }).containsExactly(NEW_BADGE.name)
    }

    @Test
    fun `produces - omits a container without badge lists and keeps the others`() {
        val tiles = mapOf(FIRST_KEY to listOf(tile("imp_1")), SECOND_KEY to listOf(tile("imp_2")))

        val result = producer.produces(
            containers = TestContainers.forTiles(tiles),
            tiles = tiles,
            badgeLists = mapOf(SECOND_KEY to mapOf("imp_2" to BadgeList())),
            sessionData = Result.success(sessionData),
        )

        assertThat(result).isEqualTo(mapOf(SECOND_KEY to mapOf("imp_2" to null)))
    }

    private fun tile(impressionId: String): ProductTileData {
        return ProductTileData(product = ProductTileData.Product(impressionId = impressionId))
    }
}
