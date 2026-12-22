package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceCellParserTest {
    @Test
    fun `parseBasicDate accepts yyyyMMdd`() {
        assertThat(DtfInvoiceCellParser.parseBasicDate("20260721")).isEqualTo(LocalDate(2026, 7, 21))
        assertThat(DtfInvoiceCellParser.parseBasicDate("20260813")).isEqualTo(LocalDate(2026, 8, 13))
    }

    @Test
    fun `parseBasicDate rejects ISO and short values`() {
        assertThat(DtfInvoiceCellParser.parseBasicDate("2026-08-13")).isNull()
        assertThat(DtfInvoiceCellParser.parseBasicDate("202608")).isNull()
    }

    @Test
    fun `parseIsoDate accepts yyyy-MM-dd`() {
        assertThat(DtfInvoiceCellParser.parseIsoDate("2026-07-28")).isEqualTo(LocalDate(2026, 7, 28))
    }

    @Test
    fun `parseIsoDate rejects compact and unpadded values`() {
        assertThat(DtfInvoiceCellParser.parseIsoDate("20260728")).isNull()
        assertThat(DtfInvoiceCellParser.parseIsoDate("2026-7-8")).isNull()
    }
}
