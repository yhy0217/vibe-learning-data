package com.faire.layout.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ExclusivitySettingsExtensionsTest {
    private val settings = mockk<Settings>()

    @Test
    fun `does not skip without reading settings when session has no retailer`() {
        assertThat(settings.shouldSkipExclusivityComputations(FakeLoggedOutSessionData)).isFalse()
    }

    @Test
    fun `does not skip when exclusivity agreements are enabled for the retailer`() {
        every { settings.get(RETAILER_TOKEN, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns true

        assertThat(settings.shouldSkipExclusivityComputations(FakeRetailerSessionData(RETAILER_TOKEN))).isFalse()
    }

    @Test
    fun `skips when exclusivity agreements are disabled for the retailer`() {
        every { settings.get(RETAILER_TOKEN, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns false

        assertThat(settings.shouldSkipExclusivityComputations(FakeRetailerSessionData(RETAILER_TOKEN))).isTrue()
    }
}
