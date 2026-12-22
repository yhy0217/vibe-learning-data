package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.layout.brand_page.BrandPageInfiniteScrollEligibility.isEnabled
import com.faire.settings.Settings
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageInfiniteScrollEligibilityTest {
    private val settings = mockk<Settings>()

    @Test
    @Requirement("BPIS-16")
    fun `reads infinite scroll from its own setting not the SDUI killswitch`() {
        val sessionData = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
        }
        every { settings.get(sessionData, BRAND_PAGE_GRID_INFINITE_SCROLL_260827) } returns true

        assertThat(isEnabled(settings, sessionData)).isTrue()
    }

    @Test
    fun `returns false when the infinite scroll setting is off`() {
        val sessionData = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
        }
        every { settings.get(sessionData, BRAND_PAGE_GRID_INFINITE_SCROLL_260827) } returns false

        assertThat(isEnabled(settings, sessionData)).isFalse()
    }

    @Test
    fun `returns false without consulting settings for a non-retailer session`() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns null
        }

        assertThat(isEnabled(settings, sessionData)).isFalse()
    }
}
