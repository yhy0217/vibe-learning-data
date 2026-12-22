package com.faire.brand.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandPageExclusivityGateTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val settings = mockk<Settings>()
    private val gate = BrandPageExclusivityGate(settings)

    @Test
    fun `is enabled when the programme is enabled for the retailer`() {
        every { settings.get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns true

        assertThat(gate.isEnabledFor(retailerToken)).isTrue()
    }

    @Test
    fun `is disabled when the programme is not enabled for the retailer`() {
        every { settings.get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns false

        assertThat(gate.isEnabledFor(retailerToken)).isFalse()
    }
}
