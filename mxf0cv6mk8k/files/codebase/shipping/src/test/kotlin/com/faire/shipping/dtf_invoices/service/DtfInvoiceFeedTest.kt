package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceFeedTest {
    @Test
    fun `only the DHL feeds share an invoice format`() {
        assertThat(DtfInvoiceFeed.entries.associateWith { it.invoiceFormat }).isEqualTo(
            mapOf(
                DtfInvoiceFeed.DHL_DUTY_INVOICES to DtfInvoiceFormat.DHL,
                DtfInvoiceFeed.DHL_SFTP to DtfInvoiceFormat.DHL,
                DtfInvoiceFeed.FEDEX_US_CA to DtfInvoiceFormat.FEDEX,
                DtfInvoiceFeed.UPS_EDI to DtfInvoiceFormat.UPS,
            ),
        )
    }
}
