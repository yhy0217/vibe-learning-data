package com.faire.shipping.pallet_shipping.persistence.brand_eligibility

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class DbPalletShippingBrandEligibilityTest {

    @Test
    fun `without an admin override the DAG decides`() {
        assertThat(brandEligibility(isEligibleFromDag = true, adminOverride = null).isEffectivelyEligible()).isTrue()
        assertThat(brandEligibility(isEligibleFromDag = false, adminOverride = null).isEffectivelyEligible()).isFalse()
    }

    @Test
    fun `a true override makes a brand eligible whatever the DAG says`() {
        assertThat(brandEligibility(isEligibleFromDag = false, adminOverride = true).isEffectivelyEligible()).isTrue()
    }

    @Test
    fun `a false override makes a brand ineligible whatever the DAG says`() {
        assertThat(brandEligibility(isEligibleFromDag = true, adminOverride = false).isEffectivelyEligible()).isFalse()
    }

    private fun brandEligibility(
        isEligibleFromDag: Boolean,
        adminOverride: Boolean?,
    ): DbPalletShippingBrandEligibility {
        return DbPalletShippingBrandEligibility(
            brandToken = Token.generate<BRAND>(),
            isEligibleFromDag = isEligibleFromDag,
            adminOverride = adminOverride,
        )
    }
}
