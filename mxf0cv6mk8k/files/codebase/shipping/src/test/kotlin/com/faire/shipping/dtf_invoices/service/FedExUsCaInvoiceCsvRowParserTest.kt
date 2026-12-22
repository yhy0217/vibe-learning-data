package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.csv.rows.Row
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Duty
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Fee
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Tax
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Unknown
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.BLANK
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.INVALID_AMOUNT
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowRejectionReason.INVALID_DATE
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_MISSING
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.NO_AMOUNT_DUE
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test

private const val FEDEX_ACCOUNT = "208232737"
private val FEDEX_ALLOWED_ACCOUNTS = setOf(FEDEX_ACCOUNT)
private val FEDEX_BILLING_CURRENCIES = mapOf(FEDEX_ACCOUNT to "USD")
private val FEDEX_CHARGE_COLUMNS = chargePairsOf(fixtureRows("dtf_invoices/fedex_us_ca_invoices.csv").first(), 105 until 155 step 2)

@TagProductArea(ProductArea.DUTIES)
internal class FedExUsCaInvoiceCsvRowParserTest {
    @Test
    fun `real rows parse invoice tracking amount and the account's billing currency`() {
        val first = parseFedExRow(
            row = fedexRow(
                carrierInvoiceId = "260276142",
                invoiceDate = "20260813",
                trackingCode = "875384370473",
                amount = "70.51",
            ),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
        ).parsedRow()
        with(first) {
            assertThat(carrierInvoiceId).isEqualTo("260276142")
            assertThat(invoiceDate).isEqualTo(LocalDate(2026, 8, 13))
            assertThat(trackingCode).isEqualTo("875384370473")
            assertThat(accountNumber).isEqualTo("208232737")
            assertThat(netChargeAmountMinor).isEqualTo(7051L)
            assertThat(invoiceCurrency).isEqualTo(CurrencyUnit.USD)
        }

        val second = parseFedExRow(
            row = fedexRow(
                carrierInvoiceId = "260581750",
                invoiceDate = "20260819",
                trackingCode = "875384370474",
                amount = "34.25",
            ),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
        ).parsedRow()
        with(second) {
            assertThat(carrierInvoiceId).isEqualTo("260581750")
            assertThat(netChargeAmountMinor).isEqualTo(3425L)
        }
    }

    @Test
    fun `blank original amount due is skipped before field parsing`() {
        val skipped = parseFedExRow(
            row = fedexRow(originalAmountDue = "", carrierInvoiceId = ""),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
        ).skipped()

        assertThat(skipped.reason).isEqualTo(NO_AMOUNT_DUE)
    }

    @Test
    fun `an account outside the allowlist is skipped carrying the observed account number`() {
        val skipped = parseFedExRow(
            row = fedexRow(accountNumber = "999999999"),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
        ).skipped()

        assertThat(skipped.reason).isEqualTo(ACCOUNT_NOT_ALLOWED)
        assertThat(skipped.observedAccountNumber).isEqualTo("999999999")
    }

    @Test
    fun `a missing account cell is skipped apart from a non-allowlisted one`() {
        val skipped = parseFedExRow(
            row = fedexRow(accountNumber = ""),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
        ).skipped()

        assertThat(skipped.reason).isEqualTo(ACCOUNT_MISSING)
        assertThat(skipped.observedAccountNumber).isNull()
    }

    @Test
    fun `an empty allowlist skips the row`() {
        val skipped = parseFedExRow(fedexRow(), setOf()).skipped()

        assertThat(skipped.reason).isEqualTo(ACCOUNT_NOT_ALLOWED)
    }

    @Test
    fun `blank invoice number is rejected`() {
        val rejected = parseFedExRow(
            row = fedexRow(carrierInvoiceId = ""),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
        ).rejected()

        assertThat(rejected.failureReasons).containsExactly("Invoice Number is blank")
        assertThat(rejected.chargeKey).isNull()
    }

    @Test
    fun `the customs value currency is not read as the billing currency`() {
        val result = parseFedExRow(fedexRow(customsValueCurrency = "AUD"), FEDEX_ALLOWED_ACCOUNTS).parsedRow()

        assertThat(result.invoiceCurrency).isEqualTo(CurrencyUnit.USD)
        assertThat(result.netChargeAmountMinor).isEqualTo(7051L)
    }

    @Test
    fun `the real blank-customs-currency Ground row parses in the account's billing currency`() {
        val blankCurrencyRow = fixtureRows("dtf_invoices/fedex_us_ca_invoices.csv")
            .single { it.cells.getOrNull(2) == "926901761" }

        val result = parseFedExRow(blankCurrencyRow, FEDEX_ALLOWED_ACCOUNTS).parsedRow()

        assertThat(result.invoiceCurrency).isEqualTo(CurrencyUnit.USD)
        assertThat(result.netChargeAmountMinor).isEqualTo(503L)
    }

    @Test
    fun `each account is billed in its own configured currency`() {
        val result = parseFedExRow(
            row = fedexRow(),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
            billingCurrencyCodesByAccountNumber = mapOf(FEDEX_ACCOUNT to "CAD"),
        ).parsedRow()

        assertThat(result.invoiceCurrency).isEqualTo(CurrencyUnit.CAD)
    }

    @Test
    fun `an allowed account with no billing currency fails instead of defaulting`() {
        assertThatThrownBy {
            parseFedExRow(fedexRow(), FEDEX_ALLOWED_ACCOUNTS, billingCurrencyCodesByAccountNumber = mapOf())
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessage("FedEx account 208232737 has no billing currency in DTF_FEDEX_BILLING_CURRENCIES")
    }

    @Test
    fun `an allowed account whose billing currency is not a currency fails`() {
        assertThatThrownBy {
            parseFedExRow(fedexRow(), FEDEX_ALLOWED_ACCOUNTS, billingCurrencyCodesByAccountNumber = mapOf(FEDEX_ACCOUNT to "XYZ"))
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessage(
                "FedEx account 208232737 has billing currency 'XYZ' in DTF_FEDEX_BILLING_CURRENCIES, which is not a currency",
            )
    }

    @Test
    fun `rows skipped before the account is allowed need no billing currency`() {
        assertThat(
            parseFedExRow(fedexRow(accountNumber = "999999999"), FEDEX_ALLOWED_ACCOUNTS, billingCurrencyCodesByAccountNumber = mapOf())
                .skipped().reason,
        ).isEqualTo(ACCOUNT_NOT_ALLOWED)
        assertThat(
            parseFedExRow(fedexRow(originalAmountDue = ""), FEDEX_ALLOWED_ACCOUNTS, billingCurrencyCodesByAccountNumber = mapOf())
                .skipped().reason,
        ).isEqualTo(NO_AMOUNT_DUE)
    }

    @Test
    fun `tracking codes keep leading zeros`() {
        val result = parseFedExRow(
            row = fedexRow(trackingCode = "000452479989"),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
        ).parsedRow()

        assertThat(result.trackingCode).isEqualTo("000452479989")
    }

    @Test
    fun `tracking codes strip hyphens and internal spaces`() {
        val result = parseFedExRow(
            row = fedexRow(trackingCode = "875-384 370473"),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
        ).parsedRow()

        assertThat(result.trackingCode).isEqualTo("875384370473")
    }

    @Test
    fun `punctuation-only tracking code is rejected as blank`() {
        val rejected = parseFedExRow(
            row = fedexRow(trackingCode = "---"),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
        ).rejected()

        with(rejected) {
            assertThat(failureReasons).containsExactly("Express or Ground Tracking ID is blank")
            assertThat(chargeKey).isNull()
        }
    }

    @Test
    fun `amounts parse after stripping thousands commas`() {
        assertThat(
            parseFedExRow(fedexRow(amount = "70.51"), FEDEX_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(7051L)
        assertThat(
            parseFedExRow(fedexRow(amount = "0.00"), FEDEX_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(0L)
        assertThat(
            parseFedExRow(fedexRow(amount = "1,234.56"), FEDEX_ALLOWED_ACCOUNTS)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(123456L)
        with(parseFedExRow(fedexRow(amount = "abc"), FEDEX_ALLOWED_ACCOUNTS).rejected()) {
            assertThat(failureReasons).containsExactly("Net Charge Amount is not a valid amount: 'abc'")
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("260276142", "875384370473"))
        }
    }

    @Test
    fun `an amount with more precision than its currency is rejected rather than rounded`() {
        val jpyBilling = mapOf(FEDEX_ACCOUNT to "JPY")
        val rejected = parseFedExRow(
            row = fedexRow(amount = "1685.50"),
            allowedAccountNumbers = FEDEX_ALLOWED_ACCOUNTS,
            billingCurrencyCodesByAccountNumber = jpyBilling,
        ).rejected()
        with(rejected) {
            assertThat(failureReasons).containsExactly("Net Charge Amount cannot be stored in JPY minor units: '1685.50'")
            assertThat(rejectionReasons).containsExactly(INVALID_AMOUNT)
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("260276142", "875384370473"))
        }
        assertThat(
            parseFedExRow(fedexRow(amount = "1685.00"), FEDEX_ALLOWED_ACCOUNTS, billingCurrencyCodesByAccountNumber = jpyBilling)
                .parsedRow().netChargeAmountMinor,
        ).isEqualTo(1685L)
    }

    @Test
    fun `rejection reasons classify each malformed cell`() {
        assertThat(
            parseFedExRow(fedexRow(carrierInvoiceId = ""), FEDEX_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(BLANK)
        assertThat(
            parseFedExRow(fedexRow(invoiceDate = "2026-08-13"), FEDEX_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(INVALID_DATE)
        assertThat(
            parseFedExRow(fedexRow(amount = "abc"), FEDEX_ALLOWED_ACCOUNTS)
                .rejected().rejectionReasons,
        ).containsExactly(INVALID_AMOUNT)
    }

    @Test
    fun `charge components are read only when charge columns are passed`() {
        val row = fedexRow(
            chargePairs = listOf(
                "Customs Duty" to "12.34",
                "Original VAT" to "45.67",
                "D&T Forwarding 3rd Party" to "12.50",
            ),
        )

        assertThat(parseFedExRow(row, FEDEX_ALLOWED_ACCOUNTS).parsedRow().chargeComponents).isNull()
        assertThat(
            parseFedExRow(row, FEDEX_ALLOWED_ACCOUNTS, FEDEX_CHARGE_COLUMNS).chargeComponents(),
        ).containsExactly(
            chargeComponent("Customs Duty", amountMinor = 1234L, category = Duty),
            chargeComponent("Original VAT", amountMinor = 4567L, category = Tax),
            chargeComponent("D&T Forwarding 3rd Party", amountMinor = 1250L, category = Fee.Disbursement),
        )
    }

    @Test
    fun `each mapped description takes its category`() {
        val mappedDescriptions = listOf(
            "Customs Duty" to Duty,
            "Merchandise Processing Fee" to Duty,
            "Original VAT" to Tax,
            "Additional Tax" to Tax,
            "D&T Forwarding 3rd Party" to Fee.Disbursement,
            "Disbursement Fee" to Fee.Disbursement,
            "Additional Tax Admin" to Fee.Standard,
            "Additional Entry Line Items Fee" to Fee.Standard,
            "Storage Fee" to Fee.Standard,
            "Union Handling Fee" to Fee.Standard,
            "Clearance Entry Fee" to Fee.Standard,
            "Food and Drug Administration Clearance" to Fee.Standard,
            "Prior Notice for Food and Drug Products" to Fee.Standard,
        )

        val categories = mappedDescriptions.associate { (description, _) ->
            description to chargeComponentsOf(fedexRow(chargePairs = listOf(description to "1.00"))).single().category
        }

        assertThat(categories).containsExactlyEntriesOf(mappedDescriptions.toMap())
    }

    @Test
    fun `an unlisted description is unknown`() {
        assertThat(chargeComponentsOf(fedexRow(chargePairs = listOf("Fuel Surcharge" to "3.00"))))
            .containsExactly(chargeComponent("Fuel Surcharge", amountMinor = 300L, category = Unknown))
    }

    @Test
    fun `description matching ignores case and surrounding spaces`() {
        assertThat(chargeComponentsOf(fedexRow(chargePairs = listOf(" customs DUTY " to "12.34"))))
            .containsExactly(chargeComponent("customs DUTY", amountMinor = 1234L, category = Duty))
    }

    @Test
    fun `blank pairs are skipped wherever they fall in the block`() {
        val row = fedexRow(chargePairs = listOf("Original VAT" to "45.67", "" to "", "Customs Duty" to "12.34"))

        assertThat(chargeComponentsOf(row)).containsExactly(
            chargeComponent("Original VAT", amountMinor = 4567L, category = Tax),
            chargeComponent("Customs Duty", amountMinor = 1234L, category = Duty),
        )
    }

    @Test
    fun `an amount with no description is an unknown component`() {
        assertThat(chargeComponentsOf(fedexRow(chargePairs = listOf("" to "5.00"))))
            .containsExactly(chargeComponent("", amountMinor = 500L, category = Unknown))
    }

    @Test
    fun `charge component amounts parse after stripping thousands commas`() {
        assertThat(chargeComponentsOf(fedexRow(amount = "1,234.56", chargePairs = listOf("Original VAT" to "1,234.56"))))
            .containsExactly(chargeComponent("Original VAT", amountMinor = 123456L, category = Tax))
    }

    @Test
    fun `a described charge component with a blank amount keeps the row and names that pair's amount column as malformed`() {
        with(rowChargeComponentsOf(fedexRow(chargePairs = listOf("Customs Duty" to "")))) {
            assertThat(components).isEmpty()
            assertThat(malformedComponents).containsExactly("Tracking ID Charge Amount is blank")
        }

        with(rowChargeComponentsOf(fedexRow(chargePairs = listOf("Original VAT" to "45.67", "" to "", "Customs Duty" to "")))) {
            assertThat(components).containsExactly(chargeComponent("Original VAT", amountMinor = 4567L, category = Tax))
            assertThat(malformedComponents).containsExactly("Tracking ID Charge Amount_3 is blank")
        }
    }

    @Test
    fun `an unreadable charge component amount keeps the row and names it as malformed`() {
        assertThat(rowChargeComponentsOf(fedexRow(chargePairs = listOf("Customs Duty" to "abc"))).malformedComponents)
            .containsExactly("Tracking ID Charge Amount is not a valid amount: 'abc'")
    }

    @Test
    fun `a malformed charge component is not checked while charge columns are not read`() {
        val row = fedexRow(chargePairs = listOf("Customs Duty" to "abc"))

        assertThat(parseFedExRow(row, FEDEX_ALLOWED_ACCOUNTS).parsedRow().netChargeAmountMinor)
            .isEqualTo(7051L)
    }

    @Test
    fun `charge components never fail the row, even if unreadable`() {
        val unreadablePairs = listOf(
            "Customs Duty" to "abc",
            "Original VAT" to "",
            "" to "N/A",
            "Storage Fee" to "12.345",
            "Union Handling Fee" to "USD 1.00",
            "Additional Tax Admin" to "(5.00)",
        )
        val row = fedexRow(chargePairs = List(FEDEX_CHARGE_COLUMNS.pairs.size) { unreadablePairs[it % unreadablePairs.size] })

        val withCharges = parseFedExRow(row, FEDEX_ALLOWED_ACCOUNTS, FEDEX_CHARGE_COLUMNS).parsedRow()

        assertThat(withCharges.copy(chargeComponents = null))
            .isEqualTo(parseFedExRow(row, FEDEX_ALLOWED_ACCOUNTS).parsedRow())
        assertThat(checkNotNull(withCharges.chargeComponents).malformedComponents).hasSize(FEDEX_CHARGE_COLUMNS.pairs.size)
    }

    private fun chargeComponentsOf(row: Row): List<DtfInvoiceChargeComponent> = rowChargeComponentsOf(row).components

    private fun rowChargeComponentsOf(row: Row): DtfInvoiceRowChargeComponents =
        parseFedExRow(row, FEDEX_ALLOWED_ACCOUNTS, FEDEX_CHARGE_COLUMNS).rowChargeComponents()

    private fun parseFedExRow(
        row: Row,
        allowedAccountNumbers: Set<String>,
        chargeColumns: DtfInvoiceChargeColumns? = null,
        billingCurrencyCodesByAccountNumber: Map<String, String> = FEDEX_BILLING_CURRENCIES,
    ): CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue> =
        FedExUsCaInvoiceCsvRowParser.parseRow(row, allowedAccountNumbers, chargeColumns, billingCurrencyCodesByAccountNumber)

    private fun fedexRow(
        accountNumber: String = "208232737",
        invoiceDate: String = "20260813",
        carrierInvoiceId: String = "260276142",
        originalAmountDue: String = "70.51",
        trackingCode: String = "875384370473",
        amount: String = "70.51",
        customsValueCurrency: String = "USD",
        chargePairs: List<Pair<String, String>> = listOf(),
    ): Row {
        val chargeCells = chargePairs.zip(FEDEX_CHARGE_COLUMNS.pairs).flatMap { (charge, columns) ->
            listOf(columns.first.index to charge.first, columns.second.index to charge.second)
        }
        return sparseRow(
            number = 2,
            size = 156,
            0 to accountNumber,
            1 to invoiceDate,
            2 to carrierInvoiceId,
            4 to originalAmountDue,
            8 to trackingCode,
            10 to amount,
            76 to customsValueCurrency,
            *chargeCells.toTypedArray(),
        )
    }
}
