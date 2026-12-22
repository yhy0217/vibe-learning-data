package com.faire.layout.proximity_insight

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.sessions.BrandSessionInfo
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.proximity_insight.ProximityInsightViewer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutProximityInsightViewerProviderTest {
    private val currentSessionInfoProvider = mockk<ActionScopedOptional<CurrentSessionInfo>>()
    private val provider = LayoutProximityInsightViewerProvider(currentSessionInfoProvider)
    private val retailerToken = Token.generate<RETAILER>()
    private val lastOrderAt = DateTime(2026, 1, 15, 0, 0)

    @Test
    fun `carries the viewer facts the decision needs off the retailer session`() {
        every { currentSessionInfoProvider.getIfInScope() } returns retailerSession()

        assertThat(provider.getViewerOrNull()).isEqualTo(
            ProximityInsightViewer(
                retailerToken = retailerToken,
                country = Country.CAN,
                identityConfirmed = true,
                isOnlineOnly = false,
                lastOrderAt = lastOrderAt,
            ),
        )
    }

    @Test
    fun `has no viewer when there is no session in scope`() {
        every { currentSessionInfoProvider.getIfInScope() } returns null

        assertThat(provider.getViewerOrNull()).isNull()
    }

    @Test
    fun `has no viewer when the session belongs to a brand rather than a retailer`() {
        every { currentSessionInfoProvider.getIfInScope() } returns mockk<BrandSessionInfo>()

        assertThat(provider.getViewerOrNull()).isNull()
    }

    private fun retailerSession(): RetailerSessionInfo {
        return mockk {
            every { retailerToken } returns this@LayoutProximityInsightViewerProviderTest.retailerToken
            every { country } returns Country.CAN
            every { identityConfirmed } returns true
            every { isOnlineOnly } returns false
            every { lastOrderAt } returns this@LayoutProximityInsightViewerProviderTest.lastOrderAt
        }
    }
}
