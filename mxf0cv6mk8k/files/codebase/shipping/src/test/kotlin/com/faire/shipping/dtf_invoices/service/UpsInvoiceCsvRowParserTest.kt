package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.rows.Row
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Complete
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Duty
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Fee
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Tax
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Unknown
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_DUTY_INVOICES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.UPS_EDI
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.BLANK
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.INVALID_AMOUNT
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.INVALID_CURRENCY
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.INVALID_DATE
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_MISSING
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test
import java.math.BigDecimal

private val UPS_ALLOWED_ACCOUNTS = setOf("C8347A")
private const val UPS_ORDINARY_FIXTURE = "dtf_invoices/ups_invoice_2212953918.csv"
private const val UPS_INTERNAL_FIXTURE = "dtf_invoices/ups_invoice_2161753295.csv"

@TagProductArea(ProductArea.DUTIES)
internal class UpsInvoiceCsvRowParserTest {
    @Test
    fun `a real charge line parses invoice date tracking account amount and currency`() {
        val result = UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(), UPS_ALLOWED_ACCOUNTS).parsedRow()

        with(result) {
            assertThat(carrierInvoiceId).isEqualTo("2212953918")
            assertThat(invoiceDate).isEqualTo(LocalDate(2026, 7, 28))
            assertThat(trackingCode).isEqualTo("1Z63W4006730792346")
            assertThat(accountNumber).isEqualTo("0000C8347A")
            assertThat(netChargeAmountMinor).isEqualTo(1685L)
            assertThat(invoiceCurrency).isEqualTo(CurrencyUnit.USD)
        }
    }

    @Test
    fun `account numbers keep letters and leading zeros`() {
        val result = UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(), UPS_ALLOWED_ACCOUNTS).parsedRow()

        assertThat(result.accountNumber).isEqualTo("0000C8347A")
    }

    @Test
    fun `an account outside the allowlist is skipped carrying the observed account number`() {
        val skipped = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(accountNumber = "9999999999"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).skipped()

        assertThat(skipped.reason).isEqualTo(ACCOUNT_NOT_ALLOWED)
        assertThat(skipped.observedAccountNumber).isEqualTo("9999999999")
    }

    @Test
    fun `a missing account cell is skipped apart from a non-allowlisted one`() {
        val skipped = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(accountNumber = ""),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).skipped()

        assertThat(skipped.reason).isEqualTo(ACCOUNT_MISSING)
        assertThat(skipped.observedAccountNumber).isNull()
    }

    @Test
    fun `an empty allowlist skips the row`() {
        val skipped = UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(), setOf()).skipped()

        assertThat(skipped.reason).isEqualTo(ACCOUNT_NOT_ALLOWED)
    }

    @Test
    fun `zero amount FRT lines and warehouse fee lines are kept`() {
        val frt = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(amount = "0.00"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).parsedRow()
        assertThat(frt.netChargeAmountMinor).isEqualTo(0L)

        val warehouse = fixtureRows(UPS_ORDINARY_FIXTURE).single { it.cells[52] == "7.83" }
        val parsedWarehouse = UpsInvoiceCsvRowParser.parseRow(warehouse, UPS_ALLOWED_ACCOUNTS).parsedRow()
        with(parsedWarehouse) {
            assertThat(netChargeAmountMinor).isEqualTo(783L)
            assertThat(trackingCode).isEqualTo("1Z63W4006730792999")
        }
    }

    @Test
    fun `blank charge class commodity rows are kept`() {
        val commodity = fixtureRows(UPS_INTERNAL_FIXTURE).single {
            it.cells.getOrNull(60) == "GLASS PLANT MISTER, GREETING CARD"
        }

        val result = UpsInvoiceCsvRowParser.parseRow(commodity, UPS_ALLOWED_ACCOUNTS).parsedRow()

        with(result) {
            assertThat(netChargeAmountMinor).isEqualTo(0L)
            assertThat(carrierInvoiceId).isEqualTo("2161753295")
        }
    }

    @Test
    fun `blank tracking code falls back to the lead shipment number`() {
        val result = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(trackingCode = "", leadShipmentNumber = "1Z63W40067"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).parsedRow()

        assertThat(result.trackingCode).isEqualTo("1Z63W40067")
    }

    @Test
    fun `tracking codes strip hyphens and internal spaces`() {
        val result = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(trackingCode = "1Z 63W400-6730792346"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).parsedRow()

        assertThat(result.trackingCode).isEqualTo("1Z63W4006730792346")
    }

    @Test
    fun `punctuation-only tracking code falls back to the lead shipment number`() {
        val result = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(trackingCode = "---", leadShipmentNumber = "1Z 63W400-67"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).parsedRow()

        assertThat(result.trackingCode).isEqualTo("1Z63W40067")
    }

    @Test
    fun `blank tracking and lead shipment is rejected with a null charge key`() {
        val rejected = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(trackingCode = "", leadShipmentNumber = ""),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).rejected()

        with(rejected) {
            assertThat(failureReasons).containsExactly("column 21 and column 14 are blank")
            assertThat(chargeKey).isNull()
        }
    }

    @Test
    fun `punctuation-only tracking and lead shipment is rejected with a null charge key`() {
        val rejected = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(trackingCode = "---", leadShipmentNumber = "---"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).rejected()

        with(rejected) {
            assertThat(failureReasons).containsExactly("column 21 and column 14 are blank")
            assertThat(chargeKey).isNull()
        }
    }

    @Test
    fun `a row with a valid charge key and a bad amount is rejected carrying the key`() {
        val rejected = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(amount = "abc"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).rejected()

        with(rejected) {
            assertThat(failureReasons).containsExactly("column 53 is not a valid amount: 'abc'")
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("2212953918", "1Z63W4006730792346"))
        }
    }

    @Test
    fun `compact dates are rejected`() {
        val rejected = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(invoiceDate = "20260728"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).rejected()

        assertThat(rejected.failureReasons).containsExactly("column 5 is not a valid date: '20260728'")
    }

    @Test
    fun `a ragged short row is rejected without throwing`() {
        val rejected = UpsInvoiceCsvRowParser.parseRow(
            row = sparseRow(number = 2, size = 6, 2 to "0000C8347A", 5 to "2212953918"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).rejected()

        with(rejected) {
            assertThat(failureReasons).isNotEmpty()
            assertThat(chargeKey).isNull()
        }
    }

    @Test
    fun `UPS amounts are strict dot decimals`() {
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "16.85"), UPS_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(1685L)
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "0.00"), UPS_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(0L)
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "1234"), UPS_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(123400L)
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "-45.00"), UPS_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(-4500L)
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "1,234.56"), UPS_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("column 53 is not a valid amount: '1,234.56'")
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "${'$'}16.85"), UPS_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("column 53 is not a valid amount: '${'$'}16.85'")
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "(16.85)"), UPS_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("column 53 is not a valid amount: '(16.85)'")
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "abc"), UPS_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("column 53 is not a valid amount: 'abc'")
    }

    @Test
    fun `an amount with more precision than its currency is rejected rather than rounded`() {
        with(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "1685.50", currency = "JPY"), UPS_ALLOWED_ACCOUNTS)
                .rejected(),
        ) {
            assertThat(failureReasons).containsExactly("column 53 cannot be stored in JPY minor units: '1685.50'")
            assertThat(rejectionReasons).containsExactly(INVALID_AMOUNT)
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("2212953918", "1Z63W4006730792346"))
        }
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "1685.00", currency = "JPY"), UPS_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(1685L)
    }

    @Test
    fun `an all-zero account is not normalized to blank`() {
        val result = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(accountNumber = "0000"),
            allowedAccountNumbers = setOf("0000"),
        ).parsedRow()

        assertThat(result.accountNumber).isEqualTo("0000")
    }

    @Test
    fun `account numbers are compared normalized and stored raw`() {
        val result = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(accountNumber = "0000c8347a"),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).parsedRow()

        assertThat(result.accountNumber).isEqualTo("0000c8347a")
    }

    @Test
    fun `ordinary invoice charge lines collapse and tie to the control total`() {
        val parsed = parseFixture(UPS_ORDINARY_FIXTURE)
        val collapsed = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = parsed,
            rejected = listOf(),
        )

        assertThat(collapsed.discardedGroups).isEmpty()
        val byTracking = collapsed.charges.associateBy { it.trackingCode }
        assertThat(byTracking.getValue("1Z63W4006730792346").netChargeAmount)
            .isEqualByComparingTo(BigDecimal("46.23"))
        assertThat(byTracking.getValue("1Z63W4006730792999").netChargeAmount)
            .isEqualByComparingTo(BigDecimal("12.83"))
        val controlTotal = BigDecimal(fixtureRows(UPS_ORDINARY_FIXTURE).first().cells[10])
        val summed = collapsed.charges.fold(BigDecimal.ZERO) { total, charge -> total + charge.netChargeAmount }
        assertThat(summed).isEqualByComparingTo(controlTotal)
    }

    @Test
    fun `internal invoice commodity rows collapse into one charge that ties to the control total`() {
        val parsed = parseFixture(UPS_INTERNAL_FIXTURE)
        assertThat(parsed).hasSize(8)

        val collapsed = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = parsed,
            rejected = listOf(),
        )

        assertThat(collapsed.charges).hasSize(1)
        with(collapsed.charges.single()) {
            assertThat(carrierInvoiceId).isEqualTo("2161753295")
            assertThat(trackingCode).isEqualTo("1ZFAIRE00000000001")
            assertThat(netChargeAmountMinor).isEqualTo(2400L)
        }
        val controlTotal = BigDecimal(fixtureRows(UPS_INTERNAL_FIXTURE).first().cells[10])
        assertThat(collapsed.charges.single().netChargeAmount).isEqualByComparingTo(controlTotal)
    }

    @Test
    fun `charge components are read only when the parser is handed its charge columns`() {
        val withoutChargeColumns = UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(), UPS_ALLOWED_ACCOUNTS)
        val withChargeColumns = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
            chargeColumns = DtfInvoiceChargeColumns.AsDeclared,
        )

        assertThat(withoutChargeColumns.parsedRow().chargeComponents).isNull()
        assertThat(withChargeColumns.chargeComponents()).containsExactly(
            chargeComponent("Duty Amount", code = "GOV 201", amountMinor = 1685L, category = Duty),
        )
    }

    @Test
    fun `charge components never fail the row, even if unreadable`() {
        val row = ordinaryChargeLine(classificationCode = "", descriptionCode = "???", description = "")

        val withCharges = UpsInvoiceCsvRowParser.parseRow(row, UPS_ALLOWED_ACCOUNTS, DtfInvoiceChargeColumns.AsDeclared).parsedRow()

        assertThat(withCharges.copy(chargeComponents = null))
            .isEqualTo(UpsInvoiceCsvRowParser.parseRow(row, UPS_ALLOWED_ACCOUNTS).parsedRow())
        assertThat(checkNotNull(withCharges.chargeComponents).components.single().category).isEqualTo(Unknown)
    }

    @Test
    fun `each mapped UPS charge code takes its category`() {
        val mappedCodes = mapOf(
            ("GOV" to "201") to Duty,
            ("GOV" to "205") to Tax,
            ("GOV" to "211") to Duty,
            ("GOV" to "212") to Duty,
            ("GOV" to "216") to Duty,
            ("GOV" to "223") to Duty,
            ("GOV" to "268") to Duty,
            ("BRK" to "301") to Fee.Standard,
            ("BRK" to "333") to Fee.Standard,
            ("BRK" to "341") to Fee.Standard,
            ("BRK" to "389") to Fee.Standard,
            ("BRK" to "390") to Fee.Standard,
            ("BRK" to "404") to Fee.Standard,
            ("BRK" to "405") to Fee.Disbursement,
            ("BRK" to "410") to Fee.Standard,
            ("BRK" to "412") to Fee.Standard,
            ("BRK" to "414") to Fee.Standard,
            ("BRK" to "419") to Fee.Standard,
            ("BRK" to "431") to Fee.Standard,
            ("BRK" to "443") to Fee.Standard,
            ("BRK" to "473") to Fee.Standard,
        )

        val categoriesByCode = mappedCodes.keys.associateWith { (classificationCode, descriptionCode) ->
            chargeComponentOf(ordinaryChargeLine(classificationCode = classificationCode, descriptionCode = descriptionCode)).category
        }

        assertThat(categoriesByCode).containsExactlyEntriesOf(mappedCodes)
    }

    @Test
    fun `transportation and unmapped brokerage codes are unknown`() {
        val transportation = chargeComponentOf(ordinaryChargeLine(classificationCode = "FRT", descriptionCode = "008"))
        val unmappedBrokerage = chargeComponentOf(ordinaryChargeLine(classificationCode = "BRK", descriptionCode = "999"))

        assertThat(transportation.category).isEqualTo(Unknown)
        assertThat(unmappedBrokerage.category).isEqualTo(Unknown)
    }

    @Test
    fun `a charge component's codes are matched ignoring case and surrounding spaces`() {
        val component = chargeComponentOf(ordinaryChargeLine(classificationCode = " gov ", descriptionCode = "201 "))

        assertThat(component.code).isEqualTo("GOV 201")
        assertThat(component.mappingKey).isEqualTo("GOV 201")
        assertThat(component.category).isEqualTo(Duty)
    }

    @Test
    fun `a charge component's mapping key keeps a blank code so it is not confused with the other code`() {
        val classificationOnly = chargeComponentOf(ordinaryChargeLine(classificationCode = "BRK", descriptionCode = ""))
        val descriptionOnly = chargeComponentOf(ordinaryChargeLine(classificationCode = "", descriptionCode = "BRK"))

        assertThat(classificationOnly.mappingKey).isEqualTo("BRK ")
        assertThat(descriptionOnly.mappingKey).isEqualTo(" BRK")
    }

    @Test
    fun `a row with no charge codes has a component with no code`() {
        val component = chargeComponentOf(ordinaryChargeLine(classificationCode = "", descriptionCode = "", description = ""))

        assertThat(component).isEqualTo(chargeComponent("", code = null, mappingKey = " ", amountMinor = 1685L, category = Unknown))
    }

    @Test
    fun `a credit row's component carries its negative net amount`() {
        val component = chargeComponentOf(ordinaryChargeLine(amount = "-5.00"))

        assertThat(component.amountMinor).isEqualTo(-500L)
    }

    @Test
    fun `ordinary invoice charges break down into their duties, taxes and fees`() {
        val collapsed = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = UPS_EDI,
            invoiceRows = parseFixture(UPS_ORDINARY_FIXTURE, DtfInvoiceChargeColumns.AsDeclared),
            rejected = listOf(),
        )

        assertThat(collapsed.charges.associate { it.trackingCode to it.breakdown }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "1Z63W4006730792346" to Complete(
                    duties = listOf(chargeDuty("", code = "GOV 201", amountMinor = 2685L)),
                    taxes = listOf(chargeTax("", code = "GOV 205", amountMinor = 1938L)),
                    fees = listOf(),
                ),
                "1Z63W4006730792999" to Complete(
                    duties = listOf(chargeDuty("", code = "GOV 201", amountMinor = 500L)),
                    taxes = listOf(),
                    fees = listOf(chargeFee("Warehouse Fees", code = "BRK 419", amountMinor = 783L)),
                ),
            ),
        )
    }

    @Test
    fun `internal invoice commodity rows with no charge codes leave the charge's breakdown complete`() {
        val collapsed = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = UPS_EDI,
            invoiceRows = parseFixture(UPS_INTERNAL_FIXTURE, DtfInvoiceChargeColumns.AsDeclared),
            rejected = listOf(),
        )

        assertThat(collapsed.charges.single().breakdown).isEqualTo(
            Complete(
                duties = listOf(chargeDuty("", code = "GOV 201", amountMinor = 1200L)),
                taxes = listOf(chargeTax("", code = "GOV 205", amountMinor = 800L)),
                fees = listOf(chargeFee("", code = "BRK 405", amountMinor = 400L, category = Fee.Disbursement)),
            ),
        )
    }

    private fun parseFixture(
        resourceName: String,
        chargeColumns: DtfInvoiceChargeColumns? = null,
    ): List<DtfCarrierInvoiceRow> {
        return fixtureRows(resourceName).map { row ->
            UpsInvoiceCsvRowParser.parseRow(row, UPS_ALLOWED_ACCOUNTS, chargeColumns).parsedRow()
        }
    }

    private fun chargeComponentOf(row: Row): DtfInvoiceChargeComponent =
        UpsInvoiceCsvRowParser.parseRow(row, UPS_ALLOWED_ACCOUNTS, DtfInvoiceChargeColumns.AsDeclared).chargeComponents().single()

    @Test
    fun `rejection reasons classify each malformed cell`() {
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(carrierInvoiceId = ""), UPS_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(BLANK)
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(invoiceDate = "20260728"), UPS_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(INVALID_DATE)
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(currency = "XYZ"), UPS_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(INVALID_CURRENCY)
        assertThat(
            UpsInvoiceCsvRowParser.parseRow(ordinaryChargeLine(amount = "1,234.56"), UPS_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(INVALID_AMOUNT)
    }

    @Test
    fun `the coalesced tracking failure is classified as blank`() {
        val rejected = UpsInvoiceCsvRowParser.parseRow(
            row = ordinaryChargeLine(trackingCode = "", leadShipmentNumber = ""),
            allowedAccountNumbers = UPS_ALLOWED_ACCOUNTS,
        ).rejected()

        assertThat(rejected.rejectionReasons).containsExactly(BLANK)
    }

    private fun ordinaryChargeLine(
        accountNumber: String = "0000C8347A",
        invoiceDate: String = "2026-07-28",
        carrierInvoiceId: String = "2212953918",
        currency: String = "USD",
        leadShipmentNumber: String = "1Z63W40067",
        trackingCode: String = "1Z63W4006730792346",
        classificationCode: String = "GOV",
        descriptionCode: String = "201",
        description: String = "Duty Amount",
        amount: String = "16.85",
    ): Row {
        return sparseRow(
            number = 1,
            size = 53,
            2 to accountNumber,
            4 to invoiceDate,
            5 to carrierInvoiceId,
            9 to currency,
            13 to leadShipmentNumber,
            20 to trackingCode,
            43 to classificationCode,
            44 to descriptionCode,
            45 to description,
            52 to amount,
        )
    }
}
