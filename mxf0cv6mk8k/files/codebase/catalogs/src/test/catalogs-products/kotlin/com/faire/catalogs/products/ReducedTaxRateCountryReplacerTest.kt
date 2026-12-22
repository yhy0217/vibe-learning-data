package com.faire.catalogs.products

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.products.service.ReducedTaxRateCountryReplacer.replaceCountryRate
import com.faire.common.ReducedTaxRate.AUT_10_VAT
import com.faire.common.ReducedTaxRate.LTU_5_VAT
import com.faire.common.ReducedTaxRate.LTU_9_VAT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class ReducedTaxRateCountryReplacerTest {
    @Test
    fun `replaces only the matching country rate`() {
        assertThat(
            replaceCountryRate(
                existingRates = listOf(LTU_9_VAT, AUT_10_VAT),
                oldRate = LTU_9_VAT,
                newRate = LTU_5_VAT,
            ),
        ).containsExactly(LTU_5_VAT, AUT_10_VAT)
    }

    @Test
    fun `leaves the list unchanged when the old rate is absent`() {
        assertThat(
            replaceCountryRate(
                existingRates = listOf(AUT_10_VAT),
                oldRate = LTU_9_VAT,
                newRate = LTU_5_VAT,
            ),
        ).containsExactly(AUT_10_VAT)
    }

    @Test
    fun `rejects replacing with a rate from a different country`() {
        assertThatThrownBy {
            replaceCountryRate(
                existingRates = listOf(LTU_9_VAT),
                oldRate = LTU_9_VAT,
                newRate = AUT_10_VAT,
            )
        }.isIllegalArgumentException("Old reduced rate LTU_9_VAT is not for the same country as AUT_10_VAT")
    }
}
