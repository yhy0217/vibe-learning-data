package com.faire.pdp.badges

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715
import com.faire.proto.badges.Badge
import com.faire.proto.badges.Badge.BadgeType.FAIRE_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.PREVIOUSLY_ORDERED
import com.faire.scope.LegacyRenderingConfig.DISCOVER
import com.faire.scope.LegacyRenderingConfig.PRODUCT_DETAILS_PAGE_PRODUCT
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class PdpPreviouslyOrderedExperimentFilterTest {
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val filter = PdpPreviouslyOrderedExperimentFilter(settings, sessionDataProvider)

    private val productToken = Token.generate<PRODUCT>()
    private val previouslyOrdered = Badge(type = PREVIOUSLY_ORDERED, displayToUser = true)
    private val bestseller = Badge(type = FAIRE_BESTSELLER, displayToUser = true)
    private val badges = mapOf(productToken to listOf(previouslyOrdered, bestseller))
    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate())

    @Test
    fun `hides previously ordered on PDP in treatment`() {
        every { sessionDataProvider.get() } returns sessionData
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715) } returns true

        val filtered = filter.filterBadges(badges, PRODUCT_DETAILS_PAGE_PRODUCT)

        with(filtered.getValue(productToken).single { it.type == PREVIOUSLY_ORDERED }) {
            assertThat(displayToUser).isFalse()
            assertThat(xpSettings).containsExactly(QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715.name)
        }
        assertThat(filtered.getValue(productToken).single { it.type == FAIRE_BESTSELLER }).isEqualTo(bestseller)
    }

    @Test
    fun `leaves previously ordered on PDP in control and stamps the experiment setting`() {
        every { sessionDataProvider.get() } returns sessionData
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715) } returns false

        val filtered = filter.filterBadges(badges, PRODUCT_DETAILS_PAGE_PRODUCT)

        with(filtered.getValue(productToken).single { it.type == PREVIOUSLY_ORDERED }) {
            assertThat(displayToUser).isTrue()
            assertThat(xpSettings).containsExactly(QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715.name)
        }
        assertThat(filtered.getValue(productToken).single { it.type == FAIRE_BESTSELLER }).isEqualTo(bestseller)
    }

    @Test
    fun `leaves previously ordered when the session has no retailer`() {
        every { sessionDataProvider.get() } returns FakeLoggedOutSessionData

        assertThat(filter.filterBadges(badges, PRODUCT_DETAILS_PAGE_PRODUCT)).isEqualTo(badges)
    }

    @Test
    fun `leaves previously ordered outside the PDP request scope`() {
        assertThat(filter.filterBadges(badges, DISCOVER)).isEqualTo(badges)
    }
}
