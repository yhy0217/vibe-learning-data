package com.faire.vendor.ups

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToGBP
import com.faire.proto.ups.UpsRateResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class UpsPickupsExtensionsTest {

    @Test
    fun `toChargedPrice returns the discounted price when it exists`() {
        // Given
        val upsRateResult = UpsRateResult(
            currencyCode = "GBP",
            grandTotalOfAllIncentedCharge = "1.95",
            grandTotalOfAllCharge = "3.00",
        )

        // When
        val chargedPrice = upsRateResult.toChargedPrice()

        // Then
        assertThat(chargedPrice).isEqualToGBP(1_95L)
    }

    @Test
    fun `toChargedPrice returns the non-discounted price when the discounted price does not exist`() {
        // Given
        val upsRateResult = UpsRateResult(
            currencyCode = "GBP",
            grandTotalOfAllCharge = "3.00",
        )

        // When
        val chargedPrice = upsRateResult.toChargedPrice()

        // Then
        assertThat(chargedPrice).isEqualToGBP(3_00L)
    }
}
