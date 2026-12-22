package com.faire.shipping.dtf_invoices.service

import com.faire.common.ResourceReader
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.csv.rows.Row
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Fee
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_DUTY_INVOICES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.UPS_EDI
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFileParse.Parsed
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFileParse.UnrecognizedLayout
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Rejected
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Skipped
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_MISSING
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.NON_SHIPMENT_LINE_TYPE
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test
import java.math.BigDecimal

private const val DHL_FIXTURE = "dtf_invoices/dhl_duty_invoice.csv"
private const val FEDEX_FIXTURE = "dtf_invoices/fedex_us_ca_invoices.csv"
private const val UPS_FIXTURE = "dtf_invoices/ups_invoice_2161753295.csv"
private const val DHL_ACCOUNT = "231838072"
private const val FEDEX_ACCOUNT = "208232737"
private const val UPS_ACCOUNT = "C8347A"

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceCsvFileParserTest {
    @Test
    fun `an empty file produces no charges`() {
        val parsed = parseCsv("")

        with(parsed) {
            assertThat(charges).isEmpty()
            assertThat(rowsParsed).isEqualTo(0)
            assertThat(skipped).isEmpty()
            assertThat(rejected).isEmpty()
        }
    }

    @Test
    fun `fails the file when the header layout is unrecognized`() {
        val parse = parseFile("Not Invoice Number,Tracking,Account,Amount")

        assertThat(parse).isInstanceOf(UnrecognizedLayout::class.java)
        val unrecognized = parse as UnrecognizedLayout
        with(unrecognized.mismatches.single()) {
            assertThat(expectedHeaderName).isEqualTo("Invoice Number")
            assertThat(actualValue).isEqualTo("Not Invoice Number")
        }
    }

    @Test
    fun `header row is consumed and matching data rows collapse`() {
        val csv = """
            Invoice Number,Tracking,Account,Amount
            INV-1,T-1,ACC-1,10.00
            INV-1,T-1,ACC-1,6.50
        """.trimIndent()

        val parsed = parseCsv(csv)

        with(parsed) {
            assertThat(charges).containsExactly(
                DtfCarrierInvoiceCharge(
                    feed = DHL_DUTY_INVOICES,
                    carrierInvoiceId = "INV-1",
                    invoiceDate = LocalDate(2026, 1, 1),
                    trackingCode = "T-1",
                    accountNumber = "ACC-1",
                    netChargeAmountMinor = 1650L,
                    invoiceCurrency = CurrencyUnit.USD,
                ),
            )
            assertThat(rowsParsed).isEqualTo(2)
            assertThat(skipped).isEmpty()
            assertThat(rejected).isEmpty()
            assertThat(discardedGroups).isEmpty()
        }
    }

    @Test
    fun `a rejected row mid-file does not abort the rest of the file`() {
        val csv = """
            Invoice Number,Tracking,Account,Amount
            INV-1,T-1,ACC-1,10.00
            INV-2,T-2,ACC-1,not-an-amount
            INV-3,T-3,ACC-1,30.00
        """.trimIndent()

        val parsed = parseCsv(csv)

        assertThat(parsed.charges.map { it.carrierInvoiceId }).containsExactly("INV-1", "INV-3")
        assertThat(parsed.rejected.single().failureReasons.single()).contains("Amount")
        assertThat(parsed.rejected.single().chargeKey).isEqualTo(DtfInvoiceChargeKey("INV-2", "T-2"))
        assertThat(parsed.discardedGroups).isEmpty()
    }

    @Test
    fun `a corrupt row discards its own invoice and tracking group`() {
        val csv = """
            Invoice Number,Tracking,Account,Amount
            INV-1,T-1,ACC-1,10.00
            INV-1,T-1,ACC-1,not-an-amount
            INV-3,T-3,ACC-1,30.00
        """.trimIndent()

        val parsed = parseCsv(csv)

        assertThat(parsed.charges.map { it.carrierInvoiceId }).containsExactly("INV-3")
        assertThat(parsed.charges.single().netChargeAmount).isEqualByComparingTo(BigDecimal("30.00"))
        with(parsed.discardedGroups.single()) {
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("INV-1", "T-1"))
            assertThat((discardReasons.single() as DtfInvoiceDiscardReason.RowRejected).rejectedRowNumbers).hasSize(1)
        }
    }

    @Test
    fun `trailing blank lines are dropped and row numbers stay physical`() {
        val csv = """
            Invoice Number,Tracking,Account,Amount
            INV-1,T-1,ACC-1,10.00

        """.trimIndent() + "\n"

        val parsed = parseCsv(csv)

        with(parsed) {
            assertThat(rowsParsed).isEqualTo(1)
            assertThat(charges.single().carrierInvoiceId).isEqualTo("INV-1")
            assertThat(charges.single().trackingCode).isEqualTo("T-1")
        }
    }

    @Test
    fun `an empty allowlist skips every row and yields no charges`() {
        val csv = """
            Invoice Number,Tracking,Account,Amount
            INV-1,T-1,ACC-1,10.00
        """.trimIndent()

        val parsed = parseCsv(csv, allowedAccounts = setOf())

        with(parsed) {
            assertThat(charges).isEmpty()
            assertThat(rowsParsed).isEqualTo(0)
            assertThat(skipped.map { it.reason }).containsExactly(ACCOUNT_NOT_ALLOWED)
        }
    }

    @Test
    fun `skips rows outside the configured DDU accounts`() {
        val parse = DtfInvoiceCsvFileParser.parse(
            feed = FEDEX_US_CA,
            rows = fixtureRows(FEDEX_FIXTURE),
            configuredAccountNumbers = setOf("999999999"),
            parser = FedExUsCaInvoiceCsvRowParser,
        ) as Parsed

        with(parse) {
            assertThat(charges).isEmpty()
            assertThat(skipped).hasSize(5)
            assertThat(skipped.map { it.reason }).containsOnly(ACCOUNT_NOT_ALLOWED)
        }
    }

    @Test
    fun `configured account numbers are normalized through the row parser`() {
        val csv = """
            Invoice Number,Tracking,Account,Amount
            INV-1,T-1,acc-1,10.00
        """.trimIndent()

        val parsed = parseCsv(csv, allowedAccounts = setOf(" acc-1 "))

        assertThat(parsed.charges.single().accountNumber).isEqualTo("acc-1")
    }

    @Test
    fun `billing currency account numbers are normalized through the row parser`() {
        val parse = DtfInvoiceCsvFileParser.parse(
            feed = FEDEX_US_CA,
            rows = fixtureRows(FEDEX_FIXTURE),
            configuredAccountNumbers = setOf(FEDEX_ACCOUNT),
            parser = FedExUsCaInvoiceCsvRowParser,
            billingCurrencyCodesByAccountNumber = mapOf(" $FEDEX_ACCOUNT " to "CAD"),
        ) as Parsed

        assertThat(parse.charges.map { it.invoiceCurrency }.distinct()).containsExactly(CurrencyUnit.CAD)
    }

    @Test
    fun `charge columns are neither checked nor read unless charge components are asked for`() {
        val csv = """
            Invoice Number,Tracking,Account,Amount,Not A Charge Column
            INV-1,T-1,ACC-1,10.00,
        """.trimIndent()

        val parsed = parseCsv(csv, parser = ChargeTestRowParser)

        assertThat(parsed.charges.single().netChargeAmountMinor).isEqualTo(1000L)
        assertThat(parsed.charges.single().breakdown).isEqualTo(DtfInvoiceChargeBreakdown.NotComputed)
    }

    @Test
    fun `charge components read from the declared charge columns break each charge down`() {
        val csv = """
            Invoice Number,Tracking,Account,Amount,Charge Description,Charge Amount,Charge Description_2,Charge Amount_2
            INV-1,T-1,ACC-1,10.00,DUTY,6.00,FEE,4.00
            INV-1,T-1,ACC-1,2.50,TAX,2.50,,
        """.trimIndent()

        val parsed = parseCsv(csv, parser = ChargeTestRowParser, readChargeComponents = true)

        assertThat(parsed.charges.single().breakdown).isEqualTo(
            DtfInvoiceChargeBreakdown.Complete(
                duties = listOf(chargeDuty("DUTY", amountMinor = 600L)),
                taxes = listOf(chargeTax("TAX", amountMinor = 250L)),
                fees = listOf(chargeFee("FEE", amountMinor = 400L)),
            ),
        )
    }

    @Test
    fun `a file missing its declared charge columns is an unrecognized layout when charge components are asked for`() {
        val csv = """
            Invoice Number,Tracking,Account,Amount,Notes
            INV-1,T-1,ACC-1,10.00,
        """.trimIndent()

        val parse = parseFile(csv, parser = ChargeTestRowParser, readChargeComponents = true)

        assertThat(parse).isEqualTo(
            UnrecognizedLayout(
                listOf(DtfInvoiceColumnMismatch(index = 4, expectedHeaderName = "Charge Description", actualValue = "Notes")),
            ),
        )
    }

    @Test
    fun `headerless columns treat row 1 as data`() {
        val csv = "INV-1,T-1,ACC-1,10.00"

        val parsed = parseCsv(csv, parser = HeaderlessTestRowParser)

        assertThat(parsed.charges.single().carrierInvoiceId).isEqualTo("INV-1")
        assertThat(parsed.rowsParsed).isEqualTo(1)
    }

    @Test
    fun `parses the FedEx fixture and ties each invoice to its Original Amount Due`() {
        val parsed = parseCsv(FEDEX_US_CA, ResourceReader.read(FEDEX_FIXTURE), setOf(FEDEX_ACCOUNT))

        with(parsed) {
            assertThat(charges).containsExactly(
                DtfCarrierInvoiceCharge(
                    feed = FEDEX_US_CA,
                    carrierInvoiceId = "260276142",
                    invoiceDate = LocalDate(2026, 8, 13),
                    trackingCode = "875384370473",
                    accountNumber = "208232737",
                    netChargeAmountMinor = 7051L,
                    invoiceCurrency = CurrencyUnit.USD,
                ),
                DtfCarrierInvoiceCharge(
                    feed = FEDEX_US_CA,
                    carrierInvoiceId = "260400001",
                    invoiceDate = LocalDate(2026, 8, 19),
                    trackingCode = "875384370001",
                    accountNumber = "208232737",
                    netChargeAmountMinor = 2000L,
                    invoiceCurrency = CurrencyUnit.USD,
                ),
                DtfCarrierInvoiceCharge(
                    feed = FEDEX_US_CA,
                    carrierInvoiceId = "260400001",
                    invoiceDate = LocalDate(2026, 8, 19),
                    trackingCode = "875384370002",
                    accountNumber = "208232737",
                    netChargeAmountMinor = 3000L,
                    invoiceCurrency = CurrencyUnit.USD,
                ),
                DtfCarrierInvoiceCharge(
                    feed = FEDEX_US_CA,
                    carrierInvoiceId = "260581750",
                    invoiceDate = LocalDate(2026, 8, 19),
                    trackingCode = "875384370474",
                    accountNumber = "208232737",
                    netChargeAmountMinor = 3425L,
                    invoiceCurrency = CurrencyUnit.USD,
                ),
                DtfCarrierInvoiceCharge(
                    feed = FEDEX_US_CA,
                    carrierInvoiceId = "926901761",
                    invoiceDate = LocalDate(2026, 8, 13),
                    trackingCode = "998000000001",
                    accountNumber = "208232737",
                    netChargeAmountMinor = 503L,
                    invoiceCurrency = CurrencyUnit.USD,
                ),
            )
            assertThat(rowsParsed).isEqualTo(5)
            assertThat(rejected).isEmpty()
            assertThat(discardedGroups).isEmpty()
        }

        val originalAmountDueByInvoice = originalAmountDueByInvoice()
        val summedByInvoice = parsed.charges.groupBy { it.carrierInvoiceId }.mapValues { invoiceCharges ->
            invoiceCharges.value.fold(BigDecimal.ZERO) { total, charge -> total + charge.netChargeAmount }
        }
        for (carrierInvoiceId in summedByInvoice.keys) {
            assertThat(summedByInvoice.getValue(carrierInvoiceId))
                .isEqualByComparingTo(originalAmountDueByInvoice.getValue(carrierInvoiceId))
        }
    }

    @Test
    fun `parses the DHL fixture to one shipment charge`() {
        val parsed = parseCsv(DHL_DUTY_INVOICES, ResourceReader.read(DHL_FIXTURE), setOf(DHL_ACCOUNT))

        with(parsed) {
            assertThat(charges).containsExactly(
                DtfCarrierInvoiceCharge(
                    feed = DHL_DUTY_INVOICES,
                    carrierInvoiceId = "BRSIR04406480",
                    invoiceDate = LocalDate(2026, 7, 21),
                    trackingCode = "2417854235",
                    accountNumber = "231838072",
                    netChargeAmountMinor = 1336L,
                    invoiceCurrency = CurrencyUnit.GBP,
                ),
            )
            assertThat(rowsParsed).isEqualTo(1)
            assertThat(skipped.single().reason).isEqualTo(NON_SHIPMENT_LINE_TYPE)
            assertThat(rejected).isEmpty()
            assertThat(discardedGroups).isEmpty()
        }
    }

    @Test
    fun `the DHL fixture breaks its charge down when charge components are read`() {
        val parsed = parseWithChargeComponents(DHL_DUTY_INVOICES, ResourceReader.read(DHL_FIXTURE), setOf(DHL_ACCOUNT))

        assertThat(parsed.charges.single().breakdown).isEqualTo(
            DtfInvoiceChargeBreakdown.Complete(
                duties = listOf(chargeDuty("IMPORT EXPORT DUTIES", code = "XX", amountMinor = 436L)),
                taxes = listOf(chargeTax("IMPORT EXPORT TAXES", code = "XB", amountMinor = 300L)),
                fees = listOf(chargeFee("DUTY TAX PAID", code = "DD", amountMinor = 600L, category = Fee.Disbursement)),
            ),
        )
    }

    @Test
    fun `the FedEx fixture breaks each charge down when charge components are read`() {
        val parsed = parseWithChargeComponents(FEDEX_US_CA, ResourceReader.read(FEDEX_FIXTURE), setOf(FEDEX_ACCOUNT))

        assertThat(parsed.charges.associate { it.trackingCode to it.breakdown }).containsExactlyEntriesOf(
            mapOf(
                "875384370473" to DtfInvoiceChargeBreakdown.Complete(
                    duties = listOf(chargeDuty("Customs Duty", amountMinor = 1234L)),
                    taxes = listOf(chargeTax("Original VAT", amountMinor = 4567L)),
                    fees = listOf(chargeFee("D&T Forwarding 3rd Party", amountMinor = 1250L, category = Fee.Disbursement)),
                ),
                "875384370001" to DtfInvoiceChargeBreakdown.Complete(
                    duties = listOf(),
                    taxes = listOf(chargeTax("Original VAT", amountMinor = 1500L)),
                    fees = listOf(chargeFee("D&T Forwarding 3rd Party", amountMinor = 500L, category = Fee.Disbursement)),
                ),
                "875384370002" to DtfInvoiceChargeBreakdown.Complete(
                    duties = listOf(chargeDuty("Customs Duty", amountMinor = 1000L)),
                    taxes = listOf(chargeTax("Original VAT", amountMinor = 1450L)),
                    fees = listOf(chargeFee("D&T Forwarding 3rd Party", amountMinor = 550L, category = Fee.Disbursement)),
                ),
                "875384370474" to DtfInvoiceChargeBreakdown.Complete(
                    duties = listOf(),
                    taxes = listOf(chargeTax("Original VAT", amountMinor = 2000L)),
                    fees = listOf(
                        chargeFee("D&T Forwarding 3rd Party", amountMinor = 925L, category = Fee.Disbursement),
                        chargeFee("Additional Tax Admin", amountMinor = 0L),
                        chargeFee("Storage Fee", amountMinor = 500L),
                    ),
                ),
                "998000000001" to DtfInvoiceChargeBreakdown.Complete(
                    duties = listOf(),
                    taxes = listOf(chargeTax("Original VAT", amountMinor = 503L)),
                    fees = listOf(),
                ),
            ),
        )
    }

    @Test
    fun `the UPS fixture breaks its charge down when charge components are read`() {
        val parsed = parseWithChargeComponents(UPS_EDI, ResourceReader.read(UPS_FIXTURE), setOf(UPS_ACCOUNT))

        assertThat(parsed.charges.single().breakdown).isEqualTo(
            DtfInvoiceChargeBreakdown.Complete(
                duties = listOf(chargeDuty("", code = "GOV 201", amountMinor = 1200L)),
                taxes = listOf(chargeTax("", code = "GOV 205", amountMinor = 800L)),
                fees = listOf(chargeFee("", code = "BRK 405", amountMinor = 400L, category = Fee.Disbursement)),
            ),
        )
    }

    @Test
    fun `parses the headerless UPS fixture and collapses its commodity rows into one charge`() {
        val parsed = parseCsv(UPS_EDI, ResourceReader.read(UPS_FIXTURE), setOf(UPS_ACCOUNT))

        with(parsed) {
            assertThat(charges).containsExactly(
                DtfCarrierInvoiceCharge(
                    feed = UPS_EDI,
                    carrierInvoiceId = "2161753295",
                    invoiceDate = LocalDate(2026, 7, 28),
                    trackingCode = "1ZFAIRE00000000001",
                    accountNumber = "0000C8347A",
                    netChargeAmountMinor = 2400L,
                    invoiceCurrency = CurrencyUnit.USD,
                ),
            )
            assertThat(rowsParsed).isEqualTo(8)
            assertThat(skipped).isEmpty()
            assertThat(rejected).isEmpty()
            assertThat(discardedGroups).isEmpty()
        }
    }

    @Test
    fun `parses a quoted field containing a comma and a newline as one record`() {
        val csv = ResourceReader.read(DHL_FIXTURE).replace(
            "\"GLASS PLANT MISTER, GREETING CARD\"",
            "\"GLASS PLANT MISTER,\nGREETING CARD\"",
        )

        val parsed = parseCsv(DHL_DUTY_INVOICES, csv, setOf(DHL_ACCOUNT))

        with(parsed.charges.single()) {
            assertThat(trackingCode).isEqualTo("2417854235")
            assertThat(netChargeAmount).isEqualByComparingTo(BigDecimal("13.36"))
        }
        assertThat(parsed.rejected).isEmpty()
    }

    @Test
    fun `a corrupt DHL row mid-file does not abort the rest of the file`() {
        val shipmentTemplate = ResourceReader.read(DHL_FIXTURE).lines().last()
        val header = ResourceReader.read(DHL_FIXTURE).lines().first()
        val csv = listOf(
            header,
            shipmentRow(shipmentTemplate, "BRSIR00000001", "20260721", "1111111111", "10.00"),
            shipmentRow(shipmentTemplate, "BRSIR00000002", "not-a-date", "2222222222", "20.00"),
            shipmentRow(shipmentTemplate, "BRSIR00000003", "20260722", "3333333333", "30.00"),
        ).joinToString("\n")

        val parsed = parseCsv(DHL_DUTY_INVOICES, csv, setOf(DHL_ACCOUNT))

        assertThat(parsed.charges.map { it.carrierInvoiceId }).containsExactly("BRSIR00000001", "BRSIR00000003")
        assertThat(parsed.rejected.single().failureReasons.single()).contains("Invoice Date")
        assertThat(parsed.rejected.single().chargeKey).isEqualTo(DtfInvoiceChargeKey("BRSIR00000002", "2222222222"))
        assertThat(parsed.discardedGroups).isEmpty()
    }

    @Test
    fun `a corrupt DHL row discards its own invoice and tracking group`() {
        val shipmentTemplate = ResourceReader.read(DHL_FIXTURE).lines().last()
        val header = ResourceReader.read(DHL_FIXTURE).lines().first()
        val csv = listOf(
            header,
            shipmentRow(shipmentTemplate, "BRSIR00000001", "20260721", "1111111111", "10.00"),
            shipmentRow(shipmentTemplate, "BRSIR00000001", "20260721", "1111111111", "not-an-amount"),
            shipmentRow(shipmentTemplate, "BRSIR00000003", "20260722", "3333333333", "30.00"),
        ).joinToString("\n")

        val parsed = parseCsv(DHL_DUTY_INVOICES, csv, setOf(DHL_ACCOUNT))

        assertThat(parsed.charges.map { it.carrierInvoiceId }).containsExactly("BRSIR00000003")
        assertThat(parsed.charges.single().netChargeAmount).isEqualByComparingTo(BigDecimal("30.00"))
        with(parsed.discardedGroups.single()) {
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("BRSIR00000001", "1111111111"))
            assertThat((discardReasons.single() as DtfInvoiceDiscardReason.RowRejected).rejectedRowNumbers).hasSize(1)
        }
    }

    @Test
    fun `trailing blank lines on the DHL fixture are dropped`() {
        val csv = ResourceReader.read(DHL_FIXTURE) + "\n\n"

        val parsed = parseCsv(DHL_DUTY_INVOICES, csv, setOf(DHL_ACCOUNT))

        assertThat(parsed.charges.single().carrierInvoiceId).isEqualTo("BRSIR04406480")
        assertThat(parsed.rowsParsed).isEqualTo(1)
    }

    @Test
    fun `an empty DHL allowlist skips shipment rows after the I line`() {
        val parsed = parseCsv(DHL_DUTY_INVOICES, ResourceReader.read(DHL_FIXTURE), setOf())

        with(parsed) {
            assertThat(charges).isEmpty()
            assertThat(rowsParsed).isEqualTo(0)
            assertThat(skipped.map { it.reason }).containsExactly(NON_SHIPMENT_LINE_TYPE, ACCOUNT_NOT_ALLOWED)
        }
    }

    @Test
    fun `a mismatched allowlist skips every shipment row`() {
        val parsed = parseCsv(DHL_DUTY_INVOICES, ResourceReader.read(DHL_FIXTURE), setOf("999999999"))

        assertThat(parsed.charges).isEmpty()
        assertThat(parsed.skipped.map { it.reason }).containsExactly(NON_SHIPMENT_LINE_TYPE, ACCOUNT_NOT_ALLOWED)
    }

    @Test
    fun `configured DHL account numbers are normalized through the carrier parser`() {
        val parsed = parseCsv(DHL_DUTY_INVOICES, ResourceReader.read(DHL_FIXTURE), setOf(" 231838072 "))

        assertThat(parsed.charges.single().accountNumber).isEqualTo("231838072")
    }

    @Test
    fun `fails the file when the DHL header layout is unrecognized`() {
        val csv = ResourceReader.read(DHL_FIXTURE).replace("Total amount (incl. VAT)", "Net Charge Amount")

        val parse = parseFileForFeed(DHL_DUTY_INVOICES, csv, setOf(DHL_ACCOUNT))

        assertThat(parse).isInstanceOf(UnrecognizedLayout::class.java)
        val unrecognized = parse as UnrecognizedLayout
        with(unrecognized.mismatches.single()) {
            assertThat(expectedHeaderName).isEqualTo("Total amount (incl. VAT)")
            assertThat(actualValue).isEqualTo("Net Charge Amount")
        }
    }

    private fun parseCsv(
        csv: String,
        allowedAccounts: Set<String> = setOf("ACC-1"),
        parser: DtfInvoiceRowParser = TestRowParser,
        feed: DtfInvoiceFeed = DHL_DUTY_INVOICES,
        readChargeComponents: Boolean = false,
    ): Parsed {
        return parseFile(csv, allowedAccounts, parser, feed, readChargeComponents) as Parsed
    }

    private fun parseCsv(
        feed: DtfInvoiceFeed,
        csv: String,
        allowedAccounts: Set<String>,
        readChargeComponents: Boolean = false,
    ): Parsed {
        return parseFileForFeed(feed, csv, allowedAccounts, readChargeComponents) as Parsed
    }

    private fun parseWithChargeComponents(feed: DtfInvoiceFeed, csv: String, allowedAccounts: Set<String>): Parsed {
        val parsed = parseCsv(feed, csv, allowedAccounts, readChargeComponents = true)
        val withoutBreakdowns = parsed.copy(charges = parsed.charges.map { it.copy(breakdown = DtfInvoiceChargeBreakdown.NotComputed) })
        assertThat(withoutBreakdowns).isEqualTo(parseCsv(feed, csv, allowedAccounts))
        return parsed
    }

    private fun parseFile(
        csv: String,
        allowedAccounts: Set<String> = setOf("ACC-1"),
        parser: DtfInvoiceRowParser = TestRowParser,
        feed: DtfInvoiceFeed = DHL_DUTY_INVOICES,
        readChargeComponents: Boolean = false,
    ): DtfInvoiceFileParse {
        return DtfInvoiceCsvFileParser.parse(
            feed = feed,
            rows = csvRows(csv),
            configuredAccountNumbers = allowedAccounts,
            parser = parser,
            readChargeComponents = readChargeComponents,
        )
    }

    private fun parseFileForFeed(
        feed: DtfInvoiceFeed,
        csv: String,
        allowedAccounts: Set<String>,
        readChargeComponents: Boolean = false,
    ): DtfInvoiceFileParse {
        return DtfInvoiceCsvFileParser.parse(
            feed = feed,
            rows = csvRows(csv),
            configuredAccountNumbers = allowedAccounts,
            parser = feed.invoiceFormat.rowParser,
            readChargeComponents = readChargeComponents,
            billingCurrencyCodesByAccountNumber = mapOf(FEDEX_ACCOUNT to "USD"),
        )
    }

    private fun originalAmountDueByInvoice(): Map<String, BigDecimal> {
        return fixtureRows(FEDEX_FIXTURE).drop(1).associate { row ->
            row.cells[2] to BigDecimal(row.cells[4])
        }
    }

    private fun shipmentRow(
        template: String,
        carrierInvoiceId: String,
        invoiceDate: String,
        trackingCode: String,
        amount: String,
    ): String {
        return template
            .replace("BRSIR04406480", carrierInvoiceId)
            .replace("20260721", invoiceDate)
            .replace("2417854235", trackingCode)
            .replace("13.36", amount)
    }
}

private enum class TestColumn(
    override val index: Int,
    override val headerName: String?,
) : DtfInvoiceColumn {
    INVOICE_NUMBER(0, "Invoice Number"),
    TRACKING_CODE(1, "Tracking"),
    ACCOUNT_NUMBER(2, "Account"),
    AMOUNT(3, "Amount"),
}

private object TestRowParser : DtfInvoiceRowParser {
    override val columns: List<DtfInvoiceColumn> = TestColumn.entries

    override val chargeColumnLayout: DtfInvoiceChargeColumnLayout = DtfInvoiceChargeColumnLayout.Fixed(listOf())

    override fun normalizeAccountNumber(value: String): String = value.trim().uppercase()

    override fun parseRow(
        row: Row,
        allowedAccountNumbers: Set<String>,
        chargeColumns: DtfInvoiceChargeColumns?,
        billingCurrencyCodesByAccountNumber: Map<String, String>,
    ): CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue> {
        return parseTestRow(row, allowedAccountNumbers, TestColumn.entries)
    }
}

private val TEST_CHARGE_CATEGORIES = listOf(
    DtfInvoiceChargeCategory.Duty,
    DtfInvoiceChargeCategory.Tax,
    Fee.Standard,
).associateBy { it.label }

private object ChargeTestRowParser : DtfInvoiceRowParser {
    override val columns: List<DtfInvoiceColumn> = TestColumn.entries

    override val chargeColumnLayout: DtfInvoiceChargeColumnLayout = DtfInvoiceChargeColumnLayout.PairBlock(
        startIndex = TestColumn.entries.size,
        firstHeader = "Charge Description",
        secondHeader = "Charge Amount",
    )

    override fun normalizeAccountNumber(value: String): String = value.trim().uppercase()

    override fun parseRow(
        row: Row,
        allowedAccountNumbers: Set<String>,
        chargeColumns: DtfInvoiceChargeColumns?,
        billingCurrencyCodesByAccountNumber: Map<String, String>,
    ): CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue> {
        val result = parseTestRow(row, allowedAccountNumbers, TestColumn.entries)
        if (result !is CsvResult.Success || chargeColumns !is DtfInvoiceChargeColumns.Pairs) {
            return result
        }
        val components = chargeColumns.pairs
            .filter { row.cell(it.first).isNotEmpty() }
            .map { pair ->
                DtfInvoiceChargeComponent(
                    name = row.cell(pair.first),
                    code = null,
                    mappingKey = row.cell(pair.first).uppercase(),
                    amountMinor = checkNotNull(BigDecimal(row.cell(pair.second)).toMinorUnitsOrNull(CurrencyUnit.USD)),
                    category = TEST_CHARGE_CATEGORIES.getValue(row.cell(pair.first)),
                )
            }
        return CsvResult.Success(
            result.value.copy(chargeComponents = DtfInvoiceRowChargeComponents(rowNumber = row.number, components = components)),
        )
    }
}

private enum class FileParserHeaderlessColumn(
    override val index: Int,
) : DtfInvoiceColumn {
    INVOICE_NUMBER(0),
    TRACKING_CODE(1),
    ACCOUNT_NUMBER(2),
    AMOUNT(3),
    ;

    override val headerName: String? get() = null
}

private object HeaderlessTestRowParser : DtfInvoiceRowParser {
    override val columns: List<DtfInvoiceColumn> = FileParserHeaderlessColumn.entries

    override val chargeColumnLayout: DtfInvoiceChargeColumnLayout = DtfInvoiceChargeColumnLayout.Headerless

    override fun normalizeAccountNumber(value: String): String = value.trim().uppercase()

    override fun parseRow(
        row: Row,
        allowedAccountNumbers: Set<String>,
        chargeColumns: DtfInvoiceChargeColumns?,
        billingCurrencyCodesByAccountNumber: Map<String, String>,
    ): CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue> {
        return parseTestRow(row, allowedAccountNumbers, FileParserHeaderlessColumn.entries)
    }
}

private fun parseTestRow(
    row: Row,
    allowedAccountNumbers: Set<String>,
    columns: List<DtfInvoiceColumn>,
): CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue> {
    val carrierInvoiceId = row.cell(columns[0]).ifEmpty { null }
    val trackingCode = row.cell(columns[1]).ifEmpty { null }
    val accountNumber = row.cell(columns[2]).ifEmpty { null }
    if (accountNumber == null) {
        return CsvResult.Failure(Skipped(row.number, ACCOUNT_MISSING))
    }
    if (accountNumber.trim().uppercase() !in allowedAccountNumbers) {
        return CsvResult.Failure(Skipped(row.number, ACCOUNT_NOT_ALLOWED, accountNumber))
    }
    val amountRaw = row.cell(columns[3])
    val failures = DtfInvoiceRowFailures()
    if (carrierInvoiceId == null) {
        failures.add(DtfInvoiceRowRejectionReason.BLANK, "${columns[0].label} is blank")
    }
    if (trackingCode == null) {
        failures.add(DtfInvoiceRowRejectionReason.BLANK, "${columns[1].label} is blank")
    }
    val amountMinor = amountRaw.toBigDecimalOrNull()?.toMinorUnitsOrNull(CurrencyUnit.USD)
    if (amountMinor == null) {
        failures.add(
            DtfInvoiceRowRejectionReason.INVALID_AMOUNT,
            "${columns[3].label} is not a valid amount: '$amountRaw'",
        )
    }
    if (failures.isNotEmpty() || carrierInvoiceId == null || trackingCode == null || amountMinor == null) {
        return CsvResult.Failure(
            Rejected(
                rowNumber = row.number,
                failureReasons = failures.failureReasons,
                rejectionReasons = failures.rejectionReasons,
                chargeKey = DtfInvoiceChargeKey.of(carrierInvoiceId, trackingCode),
            ),
        )
    }
    return CsvResult.Success(
        DtfCarrierInvoiceRow(
            rowNumber = row.number,
            carrierInvoiceId = carrierInvoiceId,
            invoiceDate = LocalDate(2026, 1, 1),
            trackingCode = trackingCode,
            accountNumber = accountNumber,
            netChargeAmountMinor = amountMinor,
            invoiceCurrency = CurrencyUnit.USD,
        ),
    )
}
