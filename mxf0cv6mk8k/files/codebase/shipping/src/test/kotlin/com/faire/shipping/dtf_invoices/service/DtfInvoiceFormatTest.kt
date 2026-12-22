package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.ShipmentCarrier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceFormatTest {
    @Test
    fun `every format can match the carrier it records as having billed us`() {
        for (format in DtfInvoiceFormat.entries) {
            assertThat(format.matchableProviders).contains(format.shipmentCarrier)
        }
    }

    @Test
    fun `the UPS format matches every UPS family carrier`() {
        assertThat(DtfInvoiceFormat.UPS.matchableProviders).isEqualTo(ShipmentCarrier.upsFamilyCarriers)
    }

    @Test
    fun `only the DHL format takes the most recent of several matches`() {
        assertThat(DtfInvoiceFormat.entries.associateWith { it.multipleMatchPolicy }).isEqualTo(
            mapOf(
                DtfInvoiceFormat.DHL to DtfInvoiceMultipleMatchPolicy.MOST_RECENT,
                DtfInvoiceFormat.FEDEX to DtfInvoiceMultipleMatchPolicy.REQUIRE_UNIQUE,
                DtfInvoiceFormat.UPS to DtfInvoiceMultipleMatchPolicy.REQUIRE_UNIQUE,
            ),
        )
    }
}
