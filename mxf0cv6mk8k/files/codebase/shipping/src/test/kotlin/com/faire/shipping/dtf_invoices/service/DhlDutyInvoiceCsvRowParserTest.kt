package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.rows.Row
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Duty
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Fee
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Tax
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Unknown
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.BLANK
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.INVALID_AMOUNT
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.INVALID_CURRENCY
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.INVALID_DATE
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.INVALID_TRACKING_CODE
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_MISSING
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.NON_SHIPMENT_LINE_TYPE
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test

private val DHL_ALLOWED_ACCOUNTS = setOf("231838072")

@TagProductArea(ProductArea.DUTIES)
internal class DhlDutyInvoiceCsvRowParserTest {
    @Test
    fun `real S row parses all seven fields`() {
        val result = DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(), DHL_ALLOWED_ACCOUNTS).parsedRow()

        with(result) {
            assertThat(carrierInvoiceId).isEqualTo("BRSIR04406480")
            assertThat(invoiceDate).isEqualTo(LocalDate(2026, 7, 21))
            assertThat(trackingCode).isEqualTo("2417854235")
            assertThat(accountNumber).isEqualTo("231838072")
            assertThat(netChargeAmountMinor).isEqualTo(1336L)
            assertThat(invoiceCurrency).isEqualTo(CurrencyUnit.GBP)
        }
    }

    @Test
    fun `real I row is skipped as a non-shipment line`() {
        val iRow = fixtureRows("dtf_invoices/dhl_duty_invoice.csv")[1]

        val skipped = DhlDutyInvoiceCsvRowParser.parseRow(iRow, DHL_ALLOWED_ACCOUNTS).skipped()

        assertThat(skipped.reason).isEqualTo(NON_SHIPMENT_LINE_TYPE)
    }

    @Test
    fun `an empty allowlist skips the row carrying the observed account number`() {
        val skipped = DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(), setOf()).skipped()

        assertThat(skipped.reason).isEqualTo(ACCOUNT_NOT_ALLOWED)
        assertThat(skipped.observedAccountNumber).isEqualTo("231838072")
    }

    @Test
    fun `a missing account cell is skipped apart from a non-allowlisted one`() {
        val skipped = DhlDutyInvoiceCsvRowParser.parseRow(
            row = dhlShipmentRow(accountNumber = ""),
            allowedAccountNumbers = setOf("231838072"),
        ).skipped()

        assertThat(skipped.reason).isEqualTo(ACCOUNT_MISSING)
        assertThat(skipped.observedAccountNumber).isNull()
    }

    @Test
    fun `tracking and account numbers keep leading zeros`() {
        val result = DhlDutyInvoiceCsvRowParser.parseRow(
            row = dhlShipmentRow(trackingCode = "0001234567", accountNumber = "0001234"),
            allowedAccountNumbers = setOf("0001234"),
        ).parsedRow()

        assertThat(result.trackingCode).isEqualTo("0001234567")
        assertThat(result.accountNumber).isEqualTo("0001234")
    }

    @Test
    fun `tracking codes strip hyphens and internal spaces`() {
        val result = DhlDutyInvoiceCsvRowParser.parseRow(
            row = dhlShipmentRow(trackingCode = "2417-854 235"),
            allowedAccountNumbers = DHL_ALLOWED_ACCOUNTS,
        ).parsedRow()

        assertThat(result.trackingCode).isEqualTo("2417854235")
    }

    @Test
    fun `decimal shipment numbers drop an all-zero fraction, keeping leading zeros`() {
        val trackingCodes = listOf("2995848623.0", "2995848623.00", "0001234567.0").map { shipmentNumber ->
            DhlDutyInvoiceCsvRowParser.parseRow(
                row = dhlShipmentRow(trackingCode = shipmentNumber),
                allowedAccountNumbers = DHL_ALLOWED_ACCOUNTS,
            ).parsedRow().trackingCode
        }

        assertThat(trackingCodes).containsExactly("2995848623", "2995848623", "0001234567")
    }

    @Test
    fun `a shipment number with a non-zero fraction rejects the row as an invalid tracking code`() {
        with(DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(trackingCode = "2995848623.5"), DHL_ALLOWED_ACCOUNTS).rejected()) {
            assertThat(failureReasons).containsExactly("Shipment Number is not a whole number: '2995848623.5'")
            assertThat(rejectionReasons).containsExactly(INVALID_TRACKING_CODE)
            assertThat(chargeKey).isNull()
        }
    }

    @Test
    fun `punctuation-only tracking code is rejected as blank`() {
        with(DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(trackingCode = "---"), DHL_ALLOWED_ACCOUNTS).rejected()) {
            assertThat(failureReasons).containsExactly("Shipment Number is blank")
            assertThat(chargeKey).isNull()
        }
    }

    @Test
    fun `zero amounts are kept`() {
        val result = DhlDutyInvoiceCsvRowParser.parseRow(
            row = dhlShipmentRow(amount = "0.00"),
            allowedAccountNumbers = DHL_ALLOWED_ACCOUNTS,
        ).parsedRow()

        assertThat(result.netChargeAmountMinor).isEqualTo(0L)
    }

    @Test
    fun `blank amount tracking or invoice number is rejected`() {
        with(DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = ""), DHL_ALLOWED_ACCOUNTS).rejected()) {
            assertThat(failureReasons).containsExactly("Total amount (incl. VAT) is blank")
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("BRSIR04406480", "2417854235"))
        }
        with(DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(trackingCode = ""), DHL_ALLOWED_ACCOUNTS).rejected()) {
            assertThat(failureReasons).containsExactly("Shipment Number is blank")
            assertThat(chargeKey).isNull()
        }
        with(DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(carrierInvoiceId = ""), DHL_ALLOWED_ACCOUNTS).rejected()) {
            assertThat(failureReasons).containsExactly("Invoice Number is blank")
            assertThat(chargeKey).isNull()
        }
    }

    @Test
    fun `invalid or blank currency is rejected`() {
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(currency = "XYZ"), DHL_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("Currency is not a valid currency: 'XYZ'")
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(currency = ""), DHL_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("Currency is blank")
    }

    @Test
    fun `comma decimals are parsed and grouped amounts are rejected`() {
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "13.36"), DHL_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(1336L)
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "1234,56"), DHL_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(123456L)
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "-1234,56"), DHL_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(-123456L)
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "0,00"), DHL_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(0L)
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "1.234,56"), DHL_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("Total amount (incl. VAT) is not a valid amount: '1.234,56'")
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "1.2345,6"), DHL_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("Total amount (incl. VAT) is not a valid amount: '1.2345,6'")
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "1,2,3"), DHL_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("Total amount (incl. VAT) is not a valid amount: '1,2,3'")
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "abc"), DHL_ALLOWED_ACCOUNTS)
                .rejected().failureReasons,
        ).containsExactly("Total amount (incl. VAT) is not a valid amount: 'abc'")
    }

    @Test
    fun `a comma-decimal amount with more precision than its currency is rejected rather than rounded`() {
        with(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "1685,50", currency = "JPY"), DHL_ALLOWED_ACCOUNTS)
                .rejected(),
        ) {
            assertThat(failureReasons)
                .containsExactly("Total amount (incl. VAT) cannot be stored in JPY minor units: '1685,50'")
            assertThat(rejectionReasons).containsExactly(INVALID_AMOUNT)
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("BRSIR04406480", "2417854235"))
        }
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "1685,00", currency = "JPY"), DHL_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(1685L)
    }

    @Test
    fun `rejection reasons classify each malformed cell`() {
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = ""), DHL_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(BLANK)
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(invoiceDate = "2026-07-21"), DHL_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(INVALID_DATE)
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(currency = "XYZ"), DHL_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(INVALID_CURRENCY)
        assertThat(
            DhlDutyInvoiceCsvRowParser.parseRow(dhlShipmentRow(amount = "1.234,56"), DHL_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(INVALID_AMOUNT)
    }

    @Test
    fun `a row failing several cells carries every distinct rejection reason once`() {
        val rejected = DhlDutyInvoiceCsvRowParser.parseRow(
            row = dhlShipmentRow(carrierInvoiceId = "", trackingCode = "", invoiceDate = "nope", amount = "abc"),
            allowedAccountNumbers = DHL_ALLOWED_ACCOUNTS,
        ).rejected()

        assertThat(rejected.rejectionReasons).containsExactlyInAnyOrder(BLANK, INVALID_DATE, INVALID_AMOUNT)
        assertThat(rejected.failureReasons).hasSize(4)
    }

    @Test
    fun `charge components are read only when charge columns are passed`() {
        val row = dhlShipmentRow(
            extraCharges = listOf(
                ExtraCharge("XX", "IMPORT EXPORT DUTIES", "4.36"),
                ExtraCharge("XB", "IMPORT EXPORT TAXES", "3.00"),
                ExtraCharge("DD", "DUTY TAX PAID", "6.00"),
            ),
        )

        assertThat(DhlDutyInvoiceCsvRowParser.parseRow(row, DHL_ALLOWED_ACCOUNTS).parsedRow().chargeComponents).isNull()
        assertThat(chargeComponentsOf(row)).containsExactly(
            chargeComponent("IMPORT EXPORT DUTIES", code = "XX", amountMinor = 436L, category = Duty),
            chargeComponent("IMPORT EXPORT TAXES", code = "XB", amountMinor = 300L, category = Tax),
            chargeComponent("DUTY TAX PAID", code = "DD", amountMinor = 600L, category = Fee.Disbursement),
        )
    }

    @Test
    fun `each mapped code takes its category`() {
        val mappedCodes = listOf(
            "XX" to Duty,
            "XU" to Duty,
            "XB" to Tax,
            "DD" to Fee.Disbursement,
            "WK" to Fee.Standard,
            "W5" to Fee.Standard,
            "WE" to Fee.Standard,
            "WJ" to Fee.Standard,
            "XM" to Fee.Standard,
            "XK" to Fee.Standard,
            "XS" to Tax,
        )

        val categories = mappedCodes.associate { (code, _) ->
            code to chargeComponentsOf(dhlShipmentRow(extraCharges = listOf(ExtraCharge(code, "CHARGE", "1.00")))).single().category
        }

        assertThat(categories).containsExactlyEntriesOf(mappedCodes.toMap())
    }

    @Test
    fun `unlisted codes are unknown`() {
        val row = dhlShipmentRow(extraCharges = listOf(ExtraCharge("FF", "FUEL SURCHARGE", "2.00")))

        assertThat(chargeComponentsOf(row)).containsExactly(
            chargeComponent("FUEL SURCHARGE", code = "FF", amountMinor = 200L, category = Unknown),
        )
    }

    @Test
    fun `code matching ignores case and surrounding spaces`() {
        assertThat(chargeComponentsOf(dhlShipmentRow(extraCharges = listOf(ExtraCharge(" xx ", " IMPORT EXPORT DUTIES ", "4.36")))))
            .containsExactly(chargeComponent("IMPORT EXPORT DUTIES", code = "XX", amountMinor = 436L, category = Duty))
    }

    @Test
    fun `slots with a blank or zero code are skipped wherever they fall`() {
        val row = dhlShipmentRow(
            extraCharges = listOf(
                ExtraCharge("XX", "IMPORT EXPORT DUTIES", "4.36"),
                ExtraCharge("0", "0", "0"),
                ExtraCharge("0.0", "0.0", "0"),
                ExtraCharge("", "", ""),
                ExtraCharge("DD", "DUTY TAX PAID", "6.00"),
            ),
        )

        assertThat(chargeComponentsOf(row).map { it.code }).containsExactly("XX", "DD")
    }

    @Test
    fun `charge component totals parse comma decimals`() {
        assertThat(chargeComponentsOf(dhlShipmentRow(extraCharges = listOf(ExtraCharge("XX", "IMPORT EXPORT DUTIES", "4,36")))))
            .containsExactly(chargeComponent("IMPORT EXPORT DUTIES", code = "XX", amountMinor = 436L, category = Duty))
    }

    @Test
    fun `a charge component with a blank total keeps the row and names that slot's total column as malformed`() {
        val row = dhlShipmentRow(
            extraCharges = listOf(ExtraCharge("XX", "IMPORT EXPORT DUTIES", "4.36"), ExtraCharge("XB", "IMPORT EXPORT TAXES", "")),
        )

        with(rowChargeComponentsOf(row)) {
            assertThat(components)
                .containsExactly(chargeComponent("IMPORT EXPORT DUTIES", code = "XX", amountMinor = 436L, category = Duty))
            assertThat(malformedComponents).containsExactly("XC2 Total is blank")
        }
    }

    @Test
    fun `an unreadable charge component total keeps the row and names it as malformed`() {
        val row = dhlShipmentRow(extraCharges = listOf(ExtraCharge("XX", "IMPORT EXPORT DUTIES", "abc")))

        assertThat(rowChargeComponentsOf(row).malformedComponents).containsExactly("XC1 Total is not a valid amount: 'abc'")
    }

    @Test
    fun `a malformed charge component is not checked while charge columns are not read`() {
        val row = dhlShipmentRow(extraCharges = listOf(ExtraCharge("XX", "IMPORT EXPORT DUTIES", "abc")))

        assertThat(DhlDutyInvoiceCsvRowParser.parseRow(row, DHL_ALLOWED_ACCOUNTS).parsedRow().netChargeAmountMinor)
            .isEqualTo(1336L)
    }

    @Test
    fun `charge components never fail the row, even if unreadable`() {
        val row = dhlShipmentRow(
            extraCharges = listOf(
                ExtraCharge("XX", "IMPORT EXPORT DUTIES", "abc"),
                ExtraCharge("XB", "", ""),
                ExtraCharge("DD", "DUTY TAX PAID", "1.234,56"),
                ExtraCharge("WK", "BONDED STORAGE", "4,365"),
                ExtraCharge("XK", "REGULATORY CHARGES", "N/A"),
                ExtraCharge("??", "???", "GBP 2.00"),
                ExtraCharge("ZZ", "", "-"),
                ExtraCharge("XX", "IMPORT EXPORT DUTIES", "1e3"),
                ExtraCharge("XB", "IMPORT EXPORT TAXES", "(2.00)"),
            ),
        )

        val withCharges = DhlDutyInvoiceCsvRowParser.parseRow(row, DHL_ALLOWED_ACCOUNTS, DtfInvoiceChargeColumns.AsDeclared).parsedRow()

        assertThat(withCharges.copy(chargeComponents = null))
            .isEqualTo(DhlDutyInvoiceCsvRowParser.parseRow(row, DHL_ALLOWED_ACCOUNTS).parsedRow())
        assertThat(checkNotNull(withCharges.chargeComponents).malformedComponents).hasSize(9)
    }

    private fun chargeComponentsOf(row: Row): List<DtfInvoiceChargeComponent> = rowChargeComponentsOf(row).components

    private fun rowChargeComponentsOf(row: Row): DtfInvoiceRowChargeComponents =
        DhlDutyInvoiceCsvRowParser.parseRow(row, DHL_ALLOWED_ACCOUNTS, DtfInvoiceChargeColumns.AsDeclared).rowChargeComponents()

    private fun dhlShipmentRow(
        carrierInvoiceId: String = "BRSIR04406480",
        invoiceDate: String = "20260721",
        accountNumber: String = "231838072",
        trackingCode: String = "2417854235",
        currency: String = "GBP",
        amount: String = "13.36",
        extraCharges: List<ExtraCharge> = listOf(),
    ): Row {
        val extraChargeCells = extraCharges.flatMapIndexed { slotIndex, extraCharge ->
            val codeIndex = 90 + 7 * slotIndex
            listOf(codeIndex to extraCharge.code, codeIndex + 1 to extraCharge.name, codeIndex + 6 to extraCharge.total)
        }
        return sparseRow(
            number = 3,
            size = 153,
            0 to "S",
            3 to carrierInvoiceId,
            7 to invoiceDate,
            11 to accountNumber,
            23 to trackingCode,
            69 to currency,
            71 to amount,
            *extraChargeCells.toTypedArray(),
        )
    }

    private data class ExtraCharge(val code: String, val name: String, val total: String)
}
