package com.faire.layout_compiler.product_tiles.producers

import com.faire.badges.GuidepostSetting
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class DebugBadgesVisibilityResolverTest {
    private val settings = mockk<Settings>()
    private val resolver = DebugBadgesVisibilityResolver(settings)

    @Test
    fun `does not show debug badges without a retailer token`() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns null
        }

        assertThat(resolver.shouldShowDebugBadges(sessionData)).isFalse()
        verify(exactly = 0) { settings.get(any<Token<RETAILER>>(), GuidepostSetting.DEBUG_BADGES_ENABLED) }
    }

    @Test
    fun `does not show debug badges when the employee is not impersonating`() {
        val testRetailerToken = Token.generate<RETAILER>()
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns testRetailerToken
            every { isEmployeeImpersonating } returns false
        }

        assertThat(resolver.shouldShowDebugBadges(sessionData)).isFalse()
        verify(exactly = 0) { settings.get(any<Token<RETAILER>>(), GuidepostSetting.DEBUG_BADGES_ENABLED) }
    }

    @Test
    fun `does not show debug badges when impersonating with the setting off`() {
        val testRetailerToken = Token.generate<RETAILER>()
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns testRetailerToken
            every { isEmployeeImpersonating } returns true
        }
        every { settings.get(testRetailerToken, GuidepostSetting.DEBUG_BADGES_ENABLED) } returns false

        assertThat(resolver.shouldShowDebugBadges(sessionData)).isFalse()
    }

    @Test
    fun `shows debug badges when impersonating with the setting on`() {
        val testRetailerToken = Token.generate<RETAILER>()
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns testRetailerToken
            every { isEmployeeImpersonating } returns true
        }
        every { settings.get(testRetailerToken, GuidepostSetting.DEBUG_BADGES_ENABLED) } returns true

        assertThat(resolver.shouldShowDebugBadges(sessionData)).isTrue()
    }
}
