package com.faire.shipping.dtf_invoices.service

import com.faire.common.toCurrencyUnit
import com.faire.csv.CsvResult
import com.faire.csv.rows.Row
import com.faire.settings.StreamlinedDtfSetting.DTF_FEDEX_BILLING_CURRENCIES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Duty
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Fee
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Tax
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeColumns.Pairs.ColumnPair
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Rejected
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Skipped
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_MISSING
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.NO_AMOUNT_DUE
import org.joda.money.CurrencyUnit
import java.math.BigDecimal

private val AMOUNT_PATTERN = Regex("^-?\\d+(\\.\\d{1,2})?$")

private enum class FedExChargeComponentType(val description: String, val category: DtfInvoiceChargeCategory) {
    CUSTOMS_DUTY(description = "CUSTOMS DUTY", category = Duty),
    MERCHANDISE_PROCESSING_FEE(description = "MERCHANDISE PROCESSING FEE", category = Duty),
    ORIGINAL_VAT(description = "ORIGINAL VAT", category = Tax),
    ADDITIONAL_TAX(description = "ADDITIONAL TAX", category = Tax),
    DUTY_AND_TAX_FORWARDING_THIRD_PARTY(description = "D&T FORWARDING 3RD PARTY", category = Fee.Disbursement),
    DISBURSEMENT_FEE(description = "DISBURSEMENT FEE", category = Fee.Disbursement),
    ADDITIONAL_TAX_ADMIN(description = "ADDITIONAL TAX ADMIN", category = Fee.Standard),
    ADDITIONAL_ENTRY_LINE_ITEMS_FEE(description = "ADDITIONAL ENTRY LINE ITEMS FEE", category = Fee.Standard),
    STORAGE_FEE(description = "STORAGE FEE", category = Fee.Standard),
    UNION_HANDLING_FEE(description = "UNION HANDLING FEE", category = Fee.Standard),
    CLEARANCE_ENTRY_FEE(description = "CLEARANCE ENTRY FEE", category = Fee.Standard),
    FOOD_AND_DRUG_ADMINISTRATION_CLEARANCE(description = "FOOD AND DRUG ADMINISTRATION CLEARANCE", category = Fee.Standard),
    PRIOR_NOTICE_FOR_FOOD_AND_DRUG_PRODUCTS(description = "PRIOR NOTICE FOR FOOD AND DRUG PRODUCTS", category = Fee.Standard),
}

private val CHARGE_CATEGORIES =
    DtfInvoiceChargeCategoryMapping(FedExChargeComponentType.entries.associate { it.description to it.category })

internal object FedExUsCaInvoiceCsvRowParser : DtfInvoiceRowParser {
    override val columns: List<DtfInvoiceColumn> = FedExUsCaInvoiceColumn.entries

    override val chargeColumnLayout: DtfInvoiceChargeColumnLayout = DtfInvoiceChargeColumnLayout.PairBlock(
        startIndex = 105,
        firstHeader = "Tracking ID Charge Description",
        secondHeader = "Tracking ID Charge Amount",
    )

    override fun normalizeAccountNumber(value: String): String = value.trim().uppercase()

    override fun parseRow(
        row: Row,
        allowedAccountNumbers: Set<String>,
        chargeColumns: DtfInvoiceChargeColumns?,
        billingCurrencyCodesByAccountNumber: Map<String, String>,
    ): CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue> {
        val originalAmountDue = row.cell(FedExUsCaInvoiceColumn.ORIGINAL_AMOUNT_DUE).ifEmpty { null }
        if (originalAmountDue == null) {
            return CsvResult.Failure(Skipped(row.number, NO_AMOUNT_DUE))
        }

        val rawAccountNumber = row.cell(FedExUsCaInvoiceColumn.ACCOUNT_NUMBER).ifEmpty { null }
        if (rawAccountNumber == null) {
            return CsvResult.Failure(Skipped(row.number, ACCOUNT_MISSING))
        }
        val accountNumber = normalizeAccountNumber(rawAccountNumber)
        if (accountNumber !in allowedAccountNumbers) {
            return CsvResult.Failure(Skipped(row.number, ACCOUNT_NOT_ALLOWED, rawAccountNumber))
        }
        val invoiceCurrency = billingCurrency(accountNumber, billingCurrencyCodesByAccountNumber)

        val failures = DtfInvoiceRowFailures()
        val carrierInvoiceId = DtfInvoiceRequiredFields.requiredString(row, FedExUsCaInvoiceColumn.INVOICE_NUMBER, failures)
        val trackingCode = DtfInvoiceRequiredFields.requiredTrackingCode(row, FedExUsCaInvoiceColumn.TRACKING_CODE, failures)
        val invoiceDate = DtfInvoiceRequiredFields.requiredBasicDate(row, FedExUsCaInvoiceColumn.INVOICE_DATE, failures)
        val netChargeAmountMinor = DtfInvoiceRequiredFields.requiredAmount(
            row = row,
            column = FedExUsCaInvoiceColumn.NET_CHARGE_AMOUNT,
            failures = failures,
            currency = invoiceCurrency,
            parseAmount = ::parseAmount,
        )
        val chargeComponents = chargeColumns?.let { chargeComponents(row, it, invoiceCurrency) }

        if (failures.isNotEmpty() ||
            carrierInvoiceId == null ||
            invoiceDate == null ||
            trackingCode == null ||
            netChargeAmountMinor == null
        ) {
            return CsvResult.Failure(
                Rejected(
                    rowNumber = row.number,
                    failureReasons = failures.failureReasons,
                    rejectionReasons = failures.rejectionReasons,
                    chargeKey = DtfInvoiceChargeKey.of(
                        carrierInvoiceId = carrierInvoiceId,
                        trackingCode = trackingCode,
                    ),
                ),
            )
        }

        return CsvResult.Success(
            DtfCarrierInvoiceRow(
                rowNumber = row.number,
                carrierInvoiceId = carrierInvoiceId,
                invoiceDate = invoiceDate,
                trackingCode = trackingCode,
                accountNumber = rawAccountNumber,
                netChargeAmountMinor = netChargeAmountMinor,
                invoiceCurrency = invoiceCurrency,
                chargeComponents = chargeComponents,
            ),
        )
    }

    private fun chargeComponents(
        row: Row,
        chargeColumns: DtfInvoiceChargeColumns,
        currency: CurrencyUnit,
    ): DtfInvoiceRowChargeComponents {
        check(chargeColumns is DtfInvoiceChargeColumns.Pairs) { "FedEx charge columns resolve to description and amount pairs" }
        val malformedComponents = DtfInvoiceRowFailures()
        return DtfInvoiceRowChargeComponents(
            rowNumber = row.number,
            components = chargeColumns.pairs.mapNotNull { chargeComponent(row, it, currency, malformedComponents) },
            malformedComponents = malformedComponents.failureReasons,
        )
    }

    private fun chargeComponent(
        row: Row,
        pair: ColumnPair,
        currency: CurrencyUnit,
        failures: DtfInvoiceRowFailures,
    ): DtfInvoiceChargeComponent? {
        val description = row.cell(pair.first).trim()
        if (description.isEmpty() && row.cell(pair.second).isBlank()) {
            return null
        }
        val amountMinor = DtfInvoiceRequiredFields.requiredAmount(
            row = row,
            column = pair.second,
            failures = failures,
            currency = currency,
            parseAmount = ::parseAmount,
        ) ?: return null
        val mappingKey = description.uppercase()
        return DtfInvoiceChargeComponent(
            name = description,
            code = null,
            mappingKey = mappingKey,
            amountMinor = amountMinor,
            category = CHARGE_CATEGORIES.categoryOf(mappingKey),
        )
    }

    private fun billingCurrency(accountNumber: String, billingCurrencyCodesByAccountNumber: Map<String, String>): CurrencyUnit {
        val code = checkNotNull(billingCurrencyCodesByAccountNumber[accountNumber]) {
            "FedEx account $accountNumber has no billing currency in ${DTF_FEDEX_BILLING_CURRENCIES.name}"
        }
        return checkNotNull(code.toCurrencyUnit()) {
            "FedEx account $accountNumber has billing currency '$code' in ${DTF_FEDEX_BILLING_CURRENCIES.name}, which is not a currency"
        }
    }

    private fun parseAmount(value: String): BigDecimal? {
        val normalized = value.replace(",", "")
        if (!AMOUNT_PATTERN.matches(normalized)) {
            return null
        }
        return BigDecimal(normalized)
    }
}

private enum class FedExUsCaInvoiceColumn(
    override val index: Int,
    override val headerName: String,
) : DtfInvoiceColumn {
    ACCOUNT_NUMBER(0, "Bill to Account Number"),
    INVOICE_DATE(1, "Invoice Date"),
    INVOICE_NUMBER(2, "Invoice Number"),
    ORIGINAL_AMOUNT_DUE(4, "Original Amount Due"),
    TRACKING_CODE(8, "Express or Ground Tracking ID"),
    NET_CHARGE_AMOUNT(10, "Net Charge Amount"),
}
