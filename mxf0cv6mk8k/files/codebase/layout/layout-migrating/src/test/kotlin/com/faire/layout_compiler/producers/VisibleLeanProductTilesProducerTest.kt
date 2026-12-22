package com.faire.layout_compiler.producers

import com.faire.badges.GuidepostSetting
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout_compiler.product_tiles.producers.DebugBadgesVisibilityResolver
import com.faire.layout_compiler.product_tiles.producers.VisibleLeanProductTilesProducer
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class VisibleLeanProductTilesProducerTest {
    private val settings = mockk<Settings>()
    private val producer = VisibleLeanProductTilesProducer(DebugBadgesVisibilityResolver(settings))

    @Test
    fun `filters badges that should not display`() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns null
        }
        val visibleBadge = Badge(displayToUser = true)
        val hiddenBadge = Badge(displayToUser = false)

        val result = producer.produces(
            leanProductTilesByScope = mapOf(
                LegacyRenderingConfig.DISCOVER to listOf(
                    LeanProductTile(badgeList = BadgeList(badges = listOf(visibleBadge, hiddenBadge))),
                ),
            ),
            sessionData = sessionData,
        )

        assertThat(result.byScope.getValue(LegacyRenderingConfig.DISCOVER).single().badgeList!!.badges)
            .containsExactly(visibleBadge)
    }

    @Test
    fun `preserves hidden badges when badge debugging is enabled`() {
        val testRetailerToken = Token.generate<RETAILER>()
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns testRetailerToken
            every { isEmployeeImpersonating } returns true
        }
        every { settings.get(testRetailerToken, GuidepostSetting.DEBUG_BADGES_ENABLED) } returns true
        val hiddenBadge = Badge(displayToUser = false)
        val tilesByScope = mapOf(
            LegacyRenderingConfig.DISCOVER to listOf(
                LeanProductTile(badgeList = BadgeList(badges = listOf(hiddenBadge))),
            ),
        )

        val result = producer.produces(tilesByScope, sessionData)

        assertThat(result.byScope).isSameAs(tilesByScope)
    }
}
