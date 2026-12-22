package com.faire.catalogs.pricing_parity.mispricing
import com.faire.catalogs.pricing_parity.mispricing.service.EgregiousMsrpOverpricingChecker.isFaireRetailPriceEgregious
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class EgregiousMsrpOverpricingCheckerTest {

    @Test
    fun `retail exactly at 1_5x reference - is egregious`() {
        assertThat(isFaireRetailPriceEgregious(faireRetailPriceCents = 1500L, referenceMsrpCents = 1000L)).isTrue()
    }

    @Test
    fun `retail just below 1_5x reference - is not egregious`() {
        assertThat(isFaireRetailPriceEgregious(faireRetailPriceCents = 1499L, referenceMsrpCents = 1000L)).isFalse()
    }

    @Test
    fun `retail just above 1_5x reference - is egregious`() {
        assertThat(isFaireRetailPriceEgregious(faireRetailPriceCents = 1501L, referenceMsrpCents = 1000L)).isTrue()
    }

    @Test
    fun `retail well below 1_5x reference - is not egregious`() {
        assertThat(isFaireRetailPriceEgregious(faireRetailPriceCents = 1000L, referenceMsrpCents = 1000L)).isFalse()
    }

    @Test
    fun `reference is zero and retail is positive - is egregious`() {
        assertThat(isFaireRetailPriceEgregious(faireRetailPriceCents = 1L, referenceMsrpCents = 0L)).isTrue()
    }

    @Test
    fun `reference is zero and retail is zero - is not egregious`() {
        assertThat(isFaireRetailPriceEgregious(faireRetailPriceCents = 0L, referenceMsrpCents = 0L)).isFalse()
    }

    @Test
    fun `reference is positive and retail is zero - is not egregious`() {
        assertThat(isFaireRetailPriceEgregious(faireRetailPriceCents = 0L, referenceMsrpCents = 1000L)).isFalse()
    }
}
