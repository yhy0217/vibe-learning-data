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
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.NON_SHIPMENT_LINE_TYPE
import org.joda.money.CurrencyUnit
import java.math.BigDecimal

private const val EMPTY_EXTRA_CHARGE_CODE = "0"

private val AMOUNT_PATTERN = Regex("^-?\\d+(\\.\\d{1,2})?$")

private enum class DhlChargeComponentType(val code: String, val category: DtfInvoiceChargeCategory) {
    IMPORT_EXPORT_DUTIES(code = "XX", category = Duty),
    ANTI_DUMPING_DUTY(code = "XU", category = Duty),
    IMPORT_EXPORT_TAXES(code = "XB", category = Tax),
    DUTY_TAX_PAID(code = "DD", category = Fee.Disbursement),
    BONDED_STORAGE(code = "WK", category = Fee.Standard),
    CLEARANCE_PROCESSING(code = "W5", category = Fee.Standard),
    MULTILINE_ENTRY(code = "WE", category = Fee.Standard),
    PERMITS_AND_LICENCES(code = "WJ", category = Fee.Standard),

    // TODO (SHIP-1687): XK "Regulatory Charges" is a fee only until DHL confirms its category.
    REGULATORY_CHARGES(code = "XK", category = Fee.Standard),

    // TODO (SHIP-1833): XS "Excise Tax" is a tax only until DHL confirms whether it is a government tax passed through.
    EXCISE_TAX(code = "XS", category = Tax),

    // TODO (SHIP-2231): XM "Regulatory Parcel/Handling Fee" is a fee only until DHL confirms its category.
    REGULATORY_PARCEL_HANDLING_FEE(code = "XM", category = Fee.Standard),
}

private val CHARGE_CATEGORIES = DtfInvoiceChargeCategoryMapping(DhlChargeComponentType.entries.associate { it.code to it.category })

private val EXTRA_CHARGE_SLOTS = (1..9).map { slotNumber ->
    val codeIndex = 90 + 7 * (slotNumber - 1)
    DhlExtraChargeSlot(
        code = DtfInvoiceRepeatedColumn(index = codeIndex, headerName = "XC$slotNumber Code"),
        name = DtfInvoiceRepeatedColumn(index = codeIndex + 1, headerName = "XC$slotNumber Name"),
        total = DtfInvoiceRepeatedColumn(index = codeIndex + 6, headerName = "XC$slotNumber Total"),
    )
}

internal object DhlDutyInvoiceCsvRowParser : DtfInvoiceRowParser {
    override val columns: List<DtfInvoiceColumn> = DhlInvoiceColumn.entries

    override val chargeColumnLayout: DtfInvoiceChargeColumnLayout = DtfInvoiceChargeColumnLayout.Fixed(
        EXTRA_CHARGE_SLOTS.flatMap { listOf(it.code, it.name, it.total) },
    )

    override fun normalizeAccountNumber(value: String): String = value.trim().uppercase()

    override fun parseRow(
        row: Row,
        allowedAccountNumbers: Set<String>,
        chargeColumns: DtfInvoiceChargeColumns?,
        billingCurrencyCodesByAccountNumber: Map<String, String>,
    ): CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue> {
        if (row.cell(DhlInvoiceColumn.LINE_TYPE) != "S") {
            return CsvResult.Failure(Skipped(row.number, NON_SHIPMENT_LINE_TYPE))
        }

        val rawAccountNumber = row.cell(DhlInvoiceColumn.ACCOUNT_NUMBER).ifEmpty { null }
        if (rawAccountNumber == null) {
            return CsvResult.Failure(Skipped(row.number, ACCOUNT_MISSING))
        }
        if (normalizeAccountNumber(rawAccountNumber) !in allowedAccountNumbers) {
            return CsvResult.Failure(Skipped(row.number, ACCOUNT_NOT_ALLOWED, rawAccountNumber))
        }

        val failures = DtfInvoiceRowFailures()
        val carrierInvoiceId = DtfInvoiceRequiredFields.requiredString(row, DhlInvoiceColumn.INVOICE_NUMBER, failures)
        val trackingCode = BlueSierraDecimalReader.requiredShipmentNumber(row, failures)
        val invoiceDate = DtfInvoiceRequiredFields.requiredBasicDate(row, DhlInvoiceColumn.INVOICE_DATE, failures)
        val invoiceCurrency = DtfInvoiceRequiredFields.requiredCurrency(row, DhlInvoiceColumn.INVOICE_CURRENCY, failures)
        val netChargeAmountMinor = DtfInvoiceRequiredFields.requiredAmount(
            row = row,
            column = DhlInvoiceColumn.NET_CHARGE_AMOUNT,
            failures = failures,
            currency = invoiceCurrency,
            parseAmount = ::parseAmount,
        )
        val chargeComponents = if (chargeColumns == null) {
            null
        } else {
            extraChargeComponents(row, invoiceCurrency)
        }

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
                chargeComponents = chargeComponents,
            ),
        )
    }

    private fun extraChargeComponents(row: Row, currency: CurrencyUnit?): DtfInvoiceRowChargeComponents {
        val malformedComponents = DtfInvoiceRowFailures()
        return DtfInvoiceRowChargeComponents(
            rowNumber = row.number,
            components = EXTRA_CHARGE_SLOTS.mapNotNull { extraChargeComponent(row, it, currency, malformedComponents) },
            malformedComponents = malformedComponents.failureReasons,
        )
    }

    private fun extraChargeComponent(
        row: Row,
        slot: DhlExtraChargeSlot,
        currency: CurrencyUnit?,
        failures: DtfInvoiceRowFailures,
    ): DtfInvoiceChargeComponent? {
        val code = row.cell(slot.code).trim().uppercase()
        if (code.isEmpty() || code == EMPTY_EXTRA_CHARGE_CODE || BlueSierraDecimalReader.isZeroDecimal(code)) {
            return null
        }
        val amountMinor = DtfInvoiceRequiredFields.requiredAmount(
            row = row,
            column = slot.total,
            failures = failures,
            currency = currency,
            parseAmount = ::parseAmount,
        ) ?: return null
        return DtfInvoiceChargeComponent(
            name = row.cell(slot.name).trim(),
            code = code,
            mappingKey = code,
            amountMinor = amountMinor,
            category = CHARGE_CATEGORIES.categoryOf(code),
        )
    }

    private fun parseAmount(value: String): BigDecimal? {
        val normalized = value.replace(",", ".")
        if (!AMOUNT_PATTERN.matches(normalized)) {
            return null
        }
        return BigDecimal(normalized)
    }
}

private enum class DhlInvoiceColumn(
    override val index: Int,
    override val headerName: String,
) : DtfInvoiceColumn {
    LINE_TYPE(0, "Line Type"),
    INVOICE_NUMBER(3, "Invoice Number"),
    INVOICE_DATE(7, "Invoice Date"),
    ACCOUNT_NUMBER(11, "Billing Account"),
    TRACKING_CODE(23, "Shipment Number"),
    INVOICE_CURRENCY(69, "Currency"),
    NET_CHARGE_AMOUNT(71, "Total amount (incl. VAT)"),
}

private data class DhlExtraChargeSlot(
    val code: DtfInvoiceColumn,
    val name: DtfInvoiceColumn,
    val total: DtfInvoiceColumn,
)

// TODO (SHIP-490): Temporary workaround. BlueSierra writes DHL's whole numbers as decimals, so DHL_DUTY_INVOICES
// sends shipment number 2995848623 as 2995848623.0 and an empty slot's code 0 as 0.0; DHL's own files do neither.
// Once DHL invoices come only from DHL_SFTP, delete this object and the INVALID_TRACKING_CODE rejection reason, and
// read the shipment number with requiredTrackingCode again.
private object BlueSierraDecimalReader {
    private val DECIMAL_NUMBER = Regex("^(\\d+)\\.(\\d+)$")
    private val ZERO_DECIMAL = Regex("^0\\.0+$")

    fun requiredShipmentNumber(row: Row, failures: DtfInvoiceRowFailures): String? {
        val column = DhlInvoiceColumn.TRACKING_CODE
        val value = row.cell(column)
        val decimal = DECIMAL_NUMBER.matchEntire(value)?.groupValues
        if (decimal != null && decimal[2].any { it != '0' }) {
            failures.add(
                DtfInvoiceRowRejectionReason.INVALID_TRACKING_CODE,
                "${column.label} is not a whole number: '$value'",
            )
            return null
        }
        val trackingCode = DtfInvoiceRequiredFields.normalizeTrackingCode(decimal?.get(1) ?: value)
        if (trackingCode == null) {
            failures.add(DtfInvoiceRowRejectionReason.BLANK, "${column.label} is blank")
        }
        return trackingCode
    }

    fun isZeroDecimal(code: String): Boolean = ZERO_DECIMAL.matches(code)
}
