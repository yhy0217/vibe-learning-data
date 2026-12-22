package com.faire.shipping.dtf_invoices.service

import com.faire.csv.CsvResult
import com.faire.csv.rows.Row
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Duty
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Fee
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Tax
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Rejected
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Skipped
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_MISSING
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED
import java.math.BigDecimal

private val AMOUNT_PATTERN = Regex("^-?\\d+(\\.\\d{1,2})?$")

private enum class UpsChargeComponentType(classificationCode: String, descriptionCode: String, val category: DtfInvoiceChargeCategory) {
    DUTY_AMOUNT(classificationCode = "GOV", descriptionCode = "201", category = Duty),
    VALUE_ADDED_TAX(classificationCode = "GOV", descriptionCode = "205", category = Tax),
    AD_DUTY(classificationCode = "GOV", descriptionCode = "211", category = Duty),
    MERCHANDISE_PROCESSING_FEE(classificationCode = "GOV", descriptionCode = "212", category = Duty),
    OTHER_GOVERNMENT_FEES(classificationCode = "GOV", descriptionCode = "216", category = Duty),
    CUSTOMS_OT(classificationCode = "GOV", descriptionCode = "223", category = Duty),
    EU_CUSTOMS_HANDLING_FEE(classificationCode = "GOV", descriptionCode = "268", category = Duty),
    INSPECTION_FEES(classificationCode = "BRK", descriptionCode = "301", category = Fee.Standard),
    BROKER_FEE(classificationCode = "BRK", descriptionCode = "333", category = Fee.Standard),
    ADDITIONAL_HANDLING_FEE(classificationCode = "BRK", descriptionCode = "341", category = Fee.Standard),
    PGA_DISCLAIM_FEE(classificationCode = "BRK", descriptionCode = "389", category = Fee.Standard),
    CPSC_PROCESSING_FEE(classificationCode = "BRK", descriptionCode = "390", category = Fee.Standard),
    ENTRY_PREP_FEE(classificationCode = "BRK", descriptionCode = "404", category = Fee.Standard),
    DISBURSEMENT_FEE(classificationCode = "BRK", descriptionCode = "405", category = Fee.Disbursement),
    ENTRY_LINE_CHARGE(classificationCode = "BRK", descriptionCode = "410", category = Fee.Standard),
    FDA_CLEARANCE(classificationCode = "BRK", descriptionCode = "412", category = Fee.Standard),
    GOVERNMENT_CONTRACTS(classificationCode = "BRK", descriptionCode = "414", category = Fee.Standard),
    WAREHOUSE_FEES(classificationCode = "BRK", descriptionCode = "419", category = Fee.Standard),
    PRE_RELEASE_NOTIFICATION_SURCHARGE(classificationCode = "BRK", descriptionCode = "431", category = Fee.Standard),
    FAX_FEES(classificationCode = "BRK", descriptionCode = "443", category = Fee.Standard),
    STORAGE_FEE(classificationCode = "BRK", descriptionCode = "473", category = Fee.Standard),
    ;

    val chargeCode = UpsChargeCode(classificationCode = classificationCode, descriptionCode = descriptionCode)
}

private val CHARGE_CATEGORIES = DtfInvoiceChargeCategoryMapping(UpsChargeComponentType.entries.associate { it.chargeCode to it.category })

internal object UpsInvoiceCsvRowParser : DtfInvoiceRowParser {
    override val columns: List<DtfInvoiceColumn> = UpsInvoiceColumn.entries

    override val chargeColumnLayout: DtfInvoiceChargeColumnLayout = DtfInvoiceChargeColumnLayout.Headerless

    override fun normalizeAccountNumber(value: String): String {
        val normalized = value.trim().uppercase()
        return normalized.trimStart('0').ifEmpty { normalized }
    }

    override fun parseRow(
        row: Row,
        allowedAccountNumbers: Set<String>,
        chargeColumns: DtfInvoiceChargeColumns?,
        billingCurrencyCodesByAccountNumber: Map<String, String>,
    ): CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue> {
        val rawAccountNumber = row.cell(UpsInvoiceColumn.ACCOUNT_NUMBER).ifEmpty { null }
        if (rawAccountNumber == null) {
            return CsvResult.Failure(Skipped(row.number, ACCOUNT_MISSING))
        }
        if (normalizeAccountNumber(rawAccountNumber) !in allowedAccountNumbers) {
            return CsvResult.Failure(Skipped(row.number, ACCOUNT_NOT_ALLOWED, rawAccountNumber))
        }

        val failures = DtfInvoiceRowFailures()
        val carrierInvoiceId = DtfInvoiceRequiredFields.requiredString(row, UpsInvoiceColumn.INVOICE_NUMBER, failures)
        val trackingCode = coalesceTracking(row, failures)
        val invoiceDate = DtfInvoiceRequiredFields.requiredIsoDate(row, UpsInvoiceColumn.INVOICE_DATE, failures)
        val invoiceCurrency = DtfInvoiceRequiredFields.requiredCurrency(row, UpsInvoiceColumn.INVOICE_CURRENCY, failures)
        val netChargeAmountMinor = DtfInvoiceRequiredFields.requiredAmount(
            row = row,
            column = UpsInvoiceColumn.NET_CHARGE_AMOUNT,
            failures = failures,
            currency = invoiceCurrency,
            parseAmount = ::parseAmount,
        )

        if (failures.isNotEmpty() ||
            carrierInvoiceId == null ||
            invoiceDate == null ||
            trackingCode == null ||
            netChargeAmountMinor == null ||
            invoiceCurrency == null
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
                chargeComponents = if (chargeColumns == null) null else chargeComponents(row, netChargeAmountMinor),
            ),
        )
    }

    private fun chargeComponents(row: Row, amountMinor: Long): DtfInvoiceRowChargeComponents {
        val chargeCode = UpsChargeCode(
            classificationCode = row.cell(UpsInvoiceColumn.CHARGE_CLASSIFICATION_CODE).trim().uppercase(),
            descriptionCode = row.cell(UpsInvoiceColumn.CHARGE_DESCRIPTION_CODE).trim().uppercase(),
        )
        val component = DtfInvoiceChargeComponent(
            name = row.cell(UpsInvoiceColumn.CHARGE_DESCRIPTION).trim(),
            code = chargeCode.displayCode,
            mappingKey = chargeCode.mappingKey,
            amountMinor = amountMinor,
            category = CHARGE_CATEGORIES.categoryOf(chargeCode),
        )
        return DtfInvoiceRowChargeComponents(rowNumber = row.number, components = listOf(component))
    }

    private fun coalesceTracking(row: Row, failures: DtfInvoiceRowFailures): String? {
        val trackingCode = DtfInvoiceRequiredFields.normalizeTrackingCode(row.cell(UpsInvoiceColumn.TRACKING_CODE))
            ?: DtfInvoiceRequiredFields.normalizeTrackingCode(row.cell(UpsInvoiceColumn.LEAD_SHIPMENT_NUMBER))
        if (trackingCode == null) {
            failures.add(
                DtfInvoiceRowRejectionReason.BLANK,
                "${UpsInvoiceColumn.TRACKING_CODE.label} and " +
                    "${UpsInvoiceColumn.LEAD_SHIPMENT_NUMBER.label} are blank",
            )
        }
        return trackingCode
    }

    private fun parseAmount(value: String): BigDecimal? {
        if (!AMOUNT_PATTERN.matches(value)) {
            return null
        }
        return BigDecimal(value)
    }
}

private enum class UpsInvoiceColumn(
    override val index: Int,
    override val headerName: String? = null,
) : DtfInvoiceColumn {
    ACCOUNT_NUMBER(2),
    INVOICE_DATE(4),
    INVOICE_NUMBER(5),
    INVOICE_CURRENCY(9),
    LEAD_SHIPMENT_NUMBER(13),
    TRACKING_CODE(20),
    CHARGE_CLASSIFICATION_CODE(43),
    CHARGE_DESCRIPTION_CODE(44),
    CHARGE_DESCRIPTION(45),
    NET_CHARGE_AMOUNT(52),
}

private data class UpsChargeCode(val classificationCode: String, val descriptionCode: String) {
    val displayCode: String?
        get() = listOf(classificationCode, descriptionCode).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { null }

    val mappingKey: String
        get() = "$classificationCode $descriptionCode"
}
