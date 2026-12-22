package com.faire.search_suggestions.producers.typeahead

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutSearchSuggestionSettings.MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class IndependentBrandCapGateTest {

    private val settings = mockk<Settings>(relaxed = true)
    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    @BeforeEach
    fun setUp() {
        setSettings(heterogeneous = false, enabled = true)
    }

    @Test
    fun `follows the toggle once eligible`() {
        assertThat(IndependentBrandCapGate.isEnabled(settings, sessionData)).isTrue()

        setSettings(heterogeneous = false, enabled = false)

        assertThat(IndependentBrandCapGate.isEnabled(settings, sessionData)).isFalse()
    }

    @Test
    fun `is disabled for ineligible retailers even when the toggle is on`() {
        assertThat(IndependentBrandCapGate.isEnabled(settings, retailerSessionData = null)).isFalse()

        setSettings(heterogeneous = true, enabled = true)
        assertThat(IndependentBrandCapGate.isEnabled(settings, sessionData)).isFalse()
    }

    private fun setSettings(heterogeneous: Boolean, enabled: Boolean) {
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns heterogeneous
        every {
            settings.get(any<RetailerSessionData>(), MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812)
        } returns enabled
    }
}
