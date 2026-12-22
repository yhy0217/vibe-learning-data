package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@TagProductArea(ProductArea.DUTIES)
internal class DtfCarrierInvoiceChargeTest {
    @Test
    fun `converts a two-decimal currency`() {
        assertThat(BigDecimal("16.85").toMinorUnitsOrNull(CurrencyUnit.USD)).isEqualTo(1685L)
        assertThat(BigDecimal("0.00").toMinorUnitsOrNull(CurrencyUnit.USD)).isEqualTo(0L)
        assertThat(BigDecimal("-16.85").toMinorUnitsOrNull(CurrencyUnit.USD)).isEqualTo(-1685L)
    }

    @Test
    fun `converts a zero-decimal currency exactly`() {
        val jpy = CurrencyUnit.JPY
        assertThat(jpy.decimalPlaces).isEqualTo(0)
        assertThat(BigDecimal("1685").toMinorUnitsOrNull(jpy)).isEqualTo(1685L)
        assertThat(BigDecimal("1685.00").toMinorUnitsOrNull(jpy)).isEqualTo(1685L)
        assertThat(BigDecimal("1685.5").toMinorUnitsOrNull(jpy)).isNull()
    }

    @Test
    fun `keeps trailing zeros beyond the currency's precision`() {
        assertThat(BigDecimal("16.8500").toMinorUnitsOrNull(CurrencyUnit.USD)).isEqualTo(1685L)
        assertThat(BigDecimal("16.5").toMinorUnitsOrNull(CurrencyUnit.USD)).isEqualTo(1650L)
    }

    @Test
    fun `rejects an amount with more precision than the currency rather than rounding`() {
        assertThat(BigDecimal("16.855").toMinorUnitsOrNull(CurrencyUnit.USD)).isNull()
        assertThat(BigDecimal("0.001").toMinorUnitsOrNull(CurrencyUnit.USD)).isNull()
    }

    @Test
    fun `rejects an amount whose minor units overflow a long`() {
        assertThat(BigDecimal("92233720368547758.08").toMinorUnitsOrNull(CurrencyUnit.USD)).isNull()
    }

    @Test
    fun `reads the stored minor units back at the currency's precision`() {
        assertThat(charge(netChargeAmountMinor = 1685L, invoiceCurrency = CurrencyUnit.USD).netChargeAmount)
            .isEqualTo(BigDecimal("16.85"))
        assertThat(charge(netChargeAmountMinor = 1685L, invoiceCurrency = CurrencyUnit.JPY).netChargeAmount)
            .isEqualTo(BigDecimal("1685"))
    }

    private fun charge(
        netChargeAmountMinor: Long,
        invoiceCurrency: CurrencyUnit,
    ): DtfCarrierInvoiceCharge = DtfCarrierInvoiceCharge(
        feed = FEDEX_US_CA,
        carrierInvoiceId = "1234567890",
        invoiceDate = LocalDate.parse("2026-09-15"),
        trackingCode = "794657110001",
        accountNumber = "123456789",
        netChargeAmountMinor = netChargeAmountMinor,
        invoiceCurrency = invoiceCurrency,
    )
}
