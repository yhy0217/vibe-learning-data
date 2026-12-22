package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.DebugBadgesVisibilityResolver
import com.faire.layout_compiler.product_tiles.producers.VisibleProductTileDataProducer
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class VisibleProductTileDataProducerTest {
    private val debugBadgesVisibilityResolver = mockk<DebugBadgesVisibilityResolver>()
    private val producer = VisibleProductTileDataProducer(debugBadgesVisibilityResolver)

    @Test
    fun `filters badges that should not display when debug badges are hidden`() {
        val sessionData = mockk<SessionData>()
        every { debugBadgesVisibilityResolver.shouldShowDebugBadges(sessionData) } returns false
        val visibleBadge = ProductTileData.Badge(displayToUser = true)
        val hiddenBadge = ProductTileData.Badge(displayToUser = false)
        val unsetBadge = ProductTileData.Badge(displayToUser = null)

        val result = producer.produces(
            productTileDataByRenderingConfig = mapOf(
                LegacyRenderingConfig.DISCOVER to listOf(
                    ProductTileData(
                        badgeList = ProductTileData.BadgeList(
                            badges = listOf(visibleBadge, hiddenBadge, unsetBadge),
                            badgeXpSettings = listOf("SOME_SETTING"),
                        ),
                    ),
                    ProductTileData(),
                ),
            ),
            sessionData = sessionData,
        )

        assertThat(result.byRenderingConfig.getValue(LegacyRenderingConfig.DISCOVER)).containsExactly(
            ProductTileData(
                badgeList = ProductTileData.BadgeList(
                    badges = listOf(visibleBadge),
                    badgeXpSettings = listOf("SOME_SETTING"),
                ),
            ),
            ProductTileData(),
        )
    }

    @Test
    fun `preserves hidden badges when debug badges should be shown`() {
        val sessionData = mockk<SessionData>()
        every { debugBadgesVisibilityResolver.shouldShowDebugBadges(sessionData) } returns true
        val hiddenBadge = ProductTileData.Badge(displayToUser = false)
        val tilesByRenderingConfig = mapOf(
            LegacyRenderingConfig.DISCOVER to listOf(
                ProductTileData(badgeList = ProductTileData.BadgeList(badges = listOf(hiddenBadge))),
            ),
        )

        val result = producer.produces(tilesByRenderingConfig, sessionData)

        assertThat(result.byRenderingConfig).isSameAs(tilesByRenderingConfig)
    }
}
