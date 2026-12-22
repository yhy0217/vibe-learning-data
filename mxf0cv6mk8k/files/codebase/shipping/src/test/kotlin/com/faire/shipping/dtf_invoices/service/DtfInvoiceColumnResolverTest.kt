package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.rows.Row
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeColumns.Pairs.ColumnPair
import com.faire.shipping.dtf_invoices.service.DtfInvoiceColumnResolution.Resolved
import com.faire.shipping.dtf_invoices.service.DtfInvoiceColumnResolution.UnrecognizedLayout
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val CHARGE_PAIR_BLOCK = DtfInvoiceChargeColumnLayout.PairBlock(
    startIndex = 2,
    firstHeader = "Charge Description",
    secondHeader = "Charge Amount",
)

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceColumnResolverTest {
    @Test
    fun `full DHL header is consumed at the declared indices`() {
        val header = fixtureRows("dtf_invoices/dhl_duty_invoice.csv").first()

        val resolution = DtfInvoiceColumnResolver.resolve(DhlDutyInvoiceCsvRowParser.columns, header)

        assertThat(resolution).isEqualTo(Resolved(headerRowConsumed = true))
        assertThat(header.cells[0]).isEqualTo("Line Type")
        assertThat(header.cells[3]).isEqualTo("Invoice Number")
        assertThat(header.cells[7]).isEqualTo("Invoice Date")
        assertThat(header.cells[11]).isEqualTo("Billing Account")
        assertThat(header.cells[23]).isEqualTo("Shipment Number")
        assertThat(header.cells[69]).isEqualTo("Currency")
        assertThat(header.cells[71]).isEqualTo("Total amount (incl. VAT)")
    }

    @Test
    fun `the DHL fixture's extra charge headers resolve with the rest of its header`() {
        val header = fixtureRows("dtf_invoices/dhl_duty_invoice.csv").first()

        val resolution = DtfInvoiceColumnResolver.resolve(
            DhlDutyInvoiceCsvRowParser.columns,
            header,
            DhlDutyInvoiceCsvRowParser.chargeColumnLayout,
        )

        assertThat(resolution).isEqualTo(Resolved(headerRowConsumed = true, chargeColumns = DtfInvoiceChargeColumns.AsDeclared))
        assertThat(header.cells[90]).isEqualTo("XC1 Code")
        assertThat(header.cells[91]).isEqualTo("XC1 Name")
        assertThat(header.cells[96]).isEqualTo("XC1 Total")
        assertThat(header.cells[152]).isEqualTo("XC9 Total")
    }

    @Test
    fun `a renamed DHL extra charge header fails the file and names the column`() {
        val headerCells = fixtureRows("dtf_invoices/dhl_duty_invoice.csv").first().cells.toMutableList()
        headerCells[110] = "XC3 Totals"

        val resolution = DtfInvoiceColumnResolver.resolve(
            DhlDutyInvoiceCsvRowParser.columns,
            Row(headerCells, number = 1),
            DhlDutyInvoiceCsvRowParser.chargeColumnLayout,
        )

        assertThat(resolution).isEqualTo(
            UnrecognizedLayout(
                listOf(DtfInvoiceColumnMismatch(index = 110, expectedHeaderName = "XC3 Total", actualValue = "XC3 Totals")),
            ),
        )
    }

    @Test
    fun `full FedEx header is consumed at the declared indices`() {
        val header = fixtureRows("dtf_invoices/fedex_us_ca_invoices.csv").first()

        val resolution = DtfInvoiceColumnResolver.resolve(FedExUsCaInvoiceCsvRowParser.columns, header)

        assertThat(resolution).isEqualTo(Resolved(headerRowConsumed = true))
        assertThat(header.cells[0]).isEqualTo("Bill to Account Number")
        assertThat(header.cells[1]).isEqualTo("Invoice Date")
        assertThat(header.cells[2]).isEqualTo("Invoice Number")
        assertThat(header.cells[4]).isEqualTo("Original Amount Due")
        assertThat(header.cells[8]).isEqualTo("Express or Ground Tracking ID")
        assertThat(header.cells[10]).isEqualTo("Net Charge Amount")
        assertThat(header.cells[76]).isEqualTo("Customs Value Currency Code")
    }

    @Test
    fun `the FedEx fixture's 25 charge pairs resolve after its header`() {
        val header = fixtureRows("dtf_invoices/fedex_us_ca_invoices.csv").first()

        val resolution = DtfInvoiceColumnResolver.resolve(
            FedExUsCaInvoiceCsvRowParser.columns,
            header,
            FedExUsCaInvoiceCsvRowParser.chargeColumnLayout,
        )

        assertThat(resolution).isEqualTo(
            Resolved(
                headerRowConsumed = true,
                chargeColumns = chargePairsOf(header, 105 until 155 step 2),
            ),
        )
    }

    @Test
    fun `a FedEx header with fewer charge pairs resolves the pairs it has`() {
        val headerCells = fixtureRows("dtf_invoices/fedex_us_ca_invoices.csv").first().cells
        val header = Row(headerCells.take(111) + "Shipment Notes", number = 1)

        val resolution = DtfInvoiceColumnResolver.resolve(
            FedExUsCaInvoiceCsvRowParser.columns,
            header,
            FedExUsCaInvoiceCsvRowParser.chargeColumnLayout,
        )

        assertThat(resolution).isEqualTo(
            Resolved(
                headerRowConsumed = true,
                chargeColumns = chargePairsOf(header, 105 until 111 step 2),
            ),
        )
    }

    @Test
    fun `headerless columns do not consume row 1`() {
        val firstRow = Row(listOf("0000C8347A", "2026-07-28"), number = 1)

        val resolution = DtfInvoiceColumnResolver.resolve(HeaderlessTestColumn.entries, firstRow)

        assertThat(resolution).isEqualTo(Resolved(headerRowConsumed = false))
    }

    @Test
    fun `a DHL data row as row 1 is an unrecognized layout`() {
        val dataRow = fixtureRows("dtf_invoices/dhl_duty_invoice.csv").last()

        val resolution = DtfInvoiceColumnResolver.resolve(DhlDutyInvoiceCsvRowParser.columns, dataRow)

        assertThat(resolution).isInstanceOf(UnrecognizedLayout::class.java)
        val mismatches = (resolution as UnrecognizedLayout).mismatches
        assertThat(mismatches.map { it.expectedHeaderName }).contains("Line Type")
        assertThat(mismatches.single { it.expectedHeaderName == "Line Type" }.actualValue).isEqualTo("S")
    }

    @Test
    fun `a renamed FedEx net charge header fails the file and names the column`() {
        val headerCells = fixtureRows("dtf_invoices/fedex_us_ca_invoices.csv").first().cells.toMutableList()
        headerCells[10] = "Transportation Charge Amount"
        val header = Row(headerCells, number = 1)

        val resolution = DtfInvoiceColumnResolver.resolve(FedExUsCaInvoiceCsvRowParser.columns, header)

        val mismatches = (resolution as UnrecognizedLayout).mismatches
        assertThat(mismatches).containsExactly(
            DtfInvoiceColumnMismatch(
                index = 10,
                expectedHeaderName = "Net Charge Amount",
                actualValue = "Transportation Charge Amount",
            ),
        )
    }

    @Test
    fun `an inserted FedEx column fails as an unrecognized layout`() {
        val headerCells = fixtureRows("dtf_invoices/fedex_us_ca_invoices.csv").first().cells.toMutableList()
        headerCells.add(0, "Inserted Column")
        val header = Row(headerCells, number = 1)

        val resolution = DtfInvoiceColumnResolver.resolve(FedExUsCaInvoiceCsvRowParser.columns, header)

        val mismatches = (resolution as UnrecognizedLayout).mismatches
        assertThat(mismatches.map { it.expectedHeaderName }).contains("Bill to Account Number", "Net Charge Amount")
        assertThat(mismatches.single { it.index == 0 }.actualValue).isEqualTo("Inserted Column")
        assertThat(mismatches.single { it.index == 10 }.actualValue).isNotEqualTo("Net Charge Amount")
    }

    @Test
    fun `header names still resolve with different case and surrounding whitespace`() {
        val headerCells = fixtureRows("dtf_invoices/dhl_duty_invoice.csv").first().cells.toMutableList()
        headerCells[3] = "  invoice number  "
        headerCells[71] = "TOTAL AMOUNT (INCL. VAT)"
        val header = Row(headerCells, number = 1)

        val resolution = DtfInvoiceColumnResolver.resolve(DhlDutyInvoiceCsvRowParser.columns, header)

        assertThat(resolution).isEqualTo(Resolved(headerRowConsumed = true))
    }

    @Test
    fun `a headerless carrier reads its headerless charge columns as declared`() {
        val firstRow = Row(listOf("0000C8347A", "2026-07-28"), number = 1)

        val resolution = DtfInvoiceColumnResolver.resolve(
            columns = HeaderlessTestColumn.entries,
            firstRow = firstRow,
            chargeColumnLayout = DtfInvoiceChargeColumnLayout.Headerless,
        )

        assertThat(resolution).isEqualTo(
            Resolved(headerRowConsumed = false, chargeColumns = DtfInvoiceChargeColumns.AsDeclared),
        )
    }

    @Test
    fun `fixed charge columns resolve as declared when their headers match`() {
        val header = header("Invoice Number", "Tracking", "XC1 Code", "XC1 Total")

        val resolution = DtfInvoiceColumnResolver.resolve(
            columns = NamedTestColumn.entries,
            firstRow = header,
            chargeColumnLayout = DtfInvoiceChargeColumnLayout.Fixed(FixedChargeTestColumn.entries),
        )

        assertThat(resolution).isEqualTo(
            Resolved(headerRowConsumed = true, chargeColumns = DtfInvoiceChargeColumns.AsDeclared),
        )
    }

    @Test
    fun `a renamed fixed charge column fails the file and names the column`() {
        val header = header("Invoice Number", "Tracking", "XC1 Code", "XC1 Charge")

        val resolution = DtfInvoiceColumnResolver.resolve(
            columns = NamedTestColumn.entries,
            firstRow = header,
            chargeColumnLayout = DtfInvoiceChargeColumnLayout.Fixed(FixedChargeTestColumn.entries),
        )

        assertThat(resolution).isEqualTo(
            UnrecognizedLayout(
                listOf(DtfInvoiceColumnMismatch(index = 3, expectedHeaderName = "XC1 Total", actualValue = "XC1 Charge")),
            ),
        )
    }

    @Test
    fun `a pair block resolves every consecutive description and amount pair`() {
        val header = header(
            "Invoice Number",
            "Tracking",
            "Charge Description",
            "Charge Amount",
            "Charge Description_2",
            "Charge Amount_2",
            "charge description_3 ",
            "CHARGE AMOUNT_3",
            "Notes",
        )

        val resolution = DtfInvoiceColumnResolver.resolve(NamedTestColumn.entries, header, CHARGE_PAIR_BLOCK)

        assertThat(resolution).isEqualTo(
            Resolved(
                headerRowConsumed = true,
                chargeColumns = DtfInvoiceChargeColumns.Pairs(
                    listOf(
                        chargePair(firstIndex = 2, suffix = ""),
                        chargePair(firstIndex = 4, suffix = "_2"),
                        chargePair(firstIndex = 6, suffix = "_3"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `a pair block of one pair at the end of the header resolves`() {
        val header = header("Invoice Number", "Tracking", "Charge Description", "Charge Amount")

        val resolution = DtfInvoiceColumnResolver.resolve(NamedTestColumn.entries, header, CHARGE_PAIR_BLOCK)

        assertThat(resolution).isEqualTo(
            Resolved(
                headerRowConsumed = true,
                chargeColumns = DtfInvoiceChargeColumns.Pairs(listOf(chargePair(firstIndex = 2, suffix = ""))),
            ),
        )
    }

    @Test
    fun `a pair block with no pairs fails the file`() {
        val header = header("Invoice Number", "Tracking", "Notes")

        val resolution = DtfInvoiceColumnResolver.resolve(NamedTestColumn.entries, header, CHARGE_PAIR_BLOCK)

        assertThat(resolution).isEqualTo(
            UnrecognizedLayout(
                listOf(DtfInvoiceColumnMismatch(index = 2, expectedHeaderName = "Charge Description", actualValue = "Notes")),
            ),
        )
    }

    @Test
    fun `a charge description not followed by its amount fails the file`() {
        val header = header(
            "Invoice Number",
            "Tracking",
            "Charge Description",
            "Charge Amount",
            "Charge Description_2",
            "Notes",
        )

        val resolution = DtfInvoiceColumnResolver.resolve(NamedTestColumn.entries, header, CHARGE_PAIR_BLOCK)

        assertThat(resolution).isEqualTo(
            UnrecognizedLayout(
                listOf(DtfInvoiceColumnMismatch(index = 5, expectedHeaderName = "Charge Amount_2", actualValue = "Notes")),
            ),
        )
    }

    @Test
    fun `a pair header after the end of the pair block fails the file`() {
        val header = header(
            "Invoice Number",
            "Tracking",
            "Charge Description",
            "Charge Amount",
            "Charge Description_3",
            "Charge Amount_3",
        )

        val resolution = DtfInvoiceColumnResolver.resolve(NamedTestColumn.entries, header, CHARGE_PAIR_BLOCK)

        assertThat(resolution).isEqualTo(
            UnrecognizedLayout(
                listOf(
                    DtfInvoiceColumnMismatch(
                        index = 4,
                        expectedHeaderName = "Charge Description_2",
                        actualValue = "Charge Description_3",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `charge column mismatches are reported after the carrier's other mismatches`() {
        val header = header("Invoice", "Tracking", "Notes")

        val resolution = DtfInvoiceColumnResolver.resolve(NamedTestColumn.entries, header, CHARGE_PAIR_BLOCK)

        assertThat((resolution as UnrecognizedLayout).mismatches.map { it.index }).containsExactly(0, 2)
    }

    @Test
    fun `every format's parser declares a charge column layout that fits its columns`() {
        for (format in DtfInvoiceFormat.entries) {
            val parser = format.rowParser

            assertThatCode { DtfInvoiceColumnResolver.resolve(parser.columns, header(), parser.chargeColumnLayout) }
                .doesNotThrowAnyException()
        }
    }

    @Test
    fun `a carrier with header names cannot declare headerless charge columns`() {
        val header = header("Invoice Number", "Tracking")

        assertThatThrownBy {
            DtfInvoiceColumnResolver.resolve(NamedTestColumn.entries, header, DtfInvoiceChargeColumnLayout.Headerless)
        }.isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `a headerless carrier cannot declare charge columns by header`() {
        val firstRow = Row(listOf("0000C8347A", "2026-07-28"), number = 1)

        assertThatThrownBy {
            DtfInvoiceColumnResolver.resolve(HeaderlessTestColumn.entries, firstRow, CHARGE_PAIR_BLOCK)
        }.isInstanceOf(IllegalStateException::class.java)
    }

    private fun header(vararg cells: String): Row = Row(cells.toList(), number = 1)

    private fun chargePair(firstIndex: Int, suffix: String): ColumnPair = ColumnPair(
        first = DtfInvoiceRepeatedColumn(index = firstIndex, headerName = "Charge Description$suffix"),
        second = DtfInvoiceRepeatedColumn(index = firstIndex + 1, headerName = "Charge Amount$suffix"),
    )
}

private enum class NamedTestColumn(
    override val index: Int,
    override val headerName: String,
) : DtfInvoiceColumn {
    INVOICE_NUMBER(0, "Invoice Number"),
    TRACKING_CODE(1, "Tracking"),
}

private enum class FixedChargeTestColumn(
    override val index: Int,
    override val headerName: String,
) : DtfInvoiceColumn {
    CHARGE_CODE(2, "XC1 Code"),
    CHARGE_TOTAL(3, "XC1 Total"),
}

private enum class HeaderlessTestColumn(
    override val index: Int,
) : DtfInvoiceColumn {
    ACCOUNT_NUMBER(0),
    INVOICE_DATE(1),
    ;

    override val headerName: String? get() = null
}
