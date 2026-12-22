package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ShouldSkipExclusivityComputationsProducerTest {
    private val settings = mockk<Settings>()
    private val producer = ShouldSkipExclusivityComputationsProducer(settings)

    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = mockk<SessionData>()

    @BeforeEach
    fun setUp() {
        every { sessionData.retailerToken } returns retailerToken
    }

    /**
     * A logged-out session skips the computation without reading the setting. The settings mock is left
     * unstubbed for that path, so reaching it would fail rather than silently return a default.
     */
    @Test
    fun `does not skip for a session with no retailer`() {
        every { sessionData.retailerToken } returns null

        assertThat(producer.produces(sessionData)).isFalse()
    }

    @Test
    fun `does not skip when exclusivity is enabled for the retailer`() {
        stubEnabled(true)

        assertThat(producer.produces(sessionData)).isFalse()
    }

    @Test
    fun `skips when exclusivity agreements are disabled for the retailer`() {
        stubEnabled(false)

        assertThat(producer.produces(sessionData)).isTrue()
    }

    private fun stubEnabled(enabled: Boolean) {
        every { settings.get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns enabled
    }
}
