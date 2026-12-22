package com.faire.shipping.dtf_invoices.service

import com.faire.common.toCurrencyUnit
import com.faire.csv.CsvResult
import com.faire.csv.rows.Row
import com.faire.shipments.normalizeForTrackingCodeLookup
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import java.math.BigDecimal

internal data class DtfInvoiceChargeKey(
    val carrierInvoiceId: String,
    val trackingCode: String,
) {
    companion object {
        fun of(carrierInvoiceId: String?, trackingCode: String?): DtfInvoiceChargeKey? {
            if (carrierInvoiceId == null || trackingCode == null) {
                return null
            }
            return DtfInvoiceChargeKey(carrierInvoiceId, trackingCode)
        }
    }
}

internal interface DtfInvoiceRowParser {
    val columns: List<DtfInvoiceColumn>

    val chargeColumnLayout: DtfInvoiceChargeColumnLayout

    fun normalizeAccountNumber(value: String): String

    /**
     * [billingCurrencyCodesByAccountNumber] maps a normalized account number to the ISO 4217 code its invoices are billed in, for
     * carriers whose rows do not state the billing currency. A parser that reads the currency from the row ignores it.
     */
    fun parseRow(
        row: Row,
        allowedAccountNumbers: Set<String>,
        chargeColumns: DtfInvoiceChargeColumns? = null,
        billingCurrencyCodesByAccountNumber: Map<String, String> = mapOf(),
    ): CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue>
}

internal sealed interface DtfInvoiceRowIssue {
    val rowNumber: Int

    /**
     * [observedAccountNumber] is the raw cell value that failed the DDU allowlist, and is populated only for
     * [DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED] — it is what tells an operator which account to add to the
     * allowlist when a carrier starts billing under a new one.
     */
    data class Skipped(
        override val rowNumber: Int,
        val reason: DtfInvoiceRowSkipReason,
        val observedAccountNumber: String? = null,
    ) : DtfInvoiceRowIssue

    /**
     * [failureReasons] keeps the human-readable messages naming the offending column; [rejectionReasons] is the
     * bounded classification of the same failures, suitable for a metric label.
     */
    data class Rejected(
        override val rowNumber: Int,
        val failureReasons: List<String>,
        val rejectionReasons: Set<DtfInvoiceRowRejectionReason>,
        val chargeKey: DtfInvoiceChargeKey?,
    ) : DtfInvoiceRowIssue
}

internal enum class DtfInvoiceRowSkipReason {
    NON_SHIPMENT_LINE_TYPE,
    NO_AMOUNT_DUE,
    ACCOUNT_MISSING,
    ACCOUNT_NOT_ALLOWED,
}

internal enum class DtfInvoiceRowRejectionReason {
    BLANK,
    INVALID_DATE,
    INVALID_CURRENCY,
    INVALID_AMOUNT,
    INVALID_TRACKING_CODE,
}

/**
 * Collects both vocabularies a rejected row needs: the per-column messages kept for debugging, and the bounded
 * reasons the row-rejection metric is labelled by.
 */
internal class DtfInvoiceRowFailures {
    private val messages = mutableListOf<String>()
    private val reasons = linkedSetOf<DtfInvoiceRowRejectionReason>()

    val failureReasons: List<String> get() = messages.toList()
    val rejectionReasons: Set<DtfInvoiceRowRejectionReason> get() = reasons.toSet()

    fun isNotEmpty(): Boolean = messages.isNotEmpty()

    fun add(reason: DtfInvoiceRowRejectionReason, message: String) {
        messages.add(message)
        reasons.add(reason)
    }
}

internal object DtfInvoiceRequiredFields {
    fun requiredString(
        row: Row,
        column: DtfInvoiceColumn,
        failures: DtfInvoiceRowFailures,
    ): String? {
        val value = row.cell(column).ifEmpty { null }
        if (value == null) {
            failures.add(DtfInvoiceRowRejectionReason.BLANK, "${column.label} is blank")
        }
        return value
    }

    fun requiredTrackingCode(
        row: Row,
        column: DtfInvoiceColumn,
        failures: DtfInvoiceRowFailures,
    ): String? {
        val trackingCode = normalizeTrackingCode(row.cell(column))
        if (trackingCode == null) {
            failures.add(DtfInvoiceRowRejectionReason.BLANK, "${column.label} is blank")
        }
        return trackingCode
    }

    fun normalizeTrackingCode(value: String): String? =
        value.normalizeForTrackingCodeLookup().ifEmpty { null }

    fun requiredBasicDate(
        row: Row,
        column: DtfInvoiceColumn,
        failures: DtfInvoiceRowFailures,
    ): LocalDate? = requiredParsedValue(
        row = row,
        column = column,
        failures = failures,
        invalidReason = DtfInvoiceRowRejectionReason.INVALID_DATE,
        parse = DtfInvoiceCellParser::parseBasicDate,
        invalidMessage = { rawValue -> "${column.label} is not a valid date: '$rawValue'" },
    )

    fun requiredIsoDate(
        row: Row,
        column: DtfInvoiceColumn,
        failures: DtfInvoiceRowFailures,
    ): LocalDate? = requiredParsedValue(
        row = row,
        column = column,
        failures = failures,
        invalidReason = DtfInvoiceRowRejectionReason.INVALID_DATE,
        parse = DtfInvoiceCellParser::parseIsoDate,
        invalidMessage = { rawValue -> "${column.label} is not a valid date: '$rawValue'" },
    )

    fun requiredCurrency(
        row: Row,
        column: DtfInvoiceColumn,
        failures: DtfInvoiceRowFailures,
    ): CurrencyUnit? = requiredParsedValue(
        row = row,
        column = column,
        failures = failures,
        invalidReason = DtfInvoiceRowRejectionReason.INVALID_CURRENCY,
        parse = String::toCurrencyUnit,
        invalidMessage = { rawValue -> "${column.label} is not a valid currency: '$rawValue'" },
    )

    fun requiredAmount(
        row: Row,
        column: DtfInvoiceColumn,
        failures: DtfInvoiceRowFailures,
        currency: CurrencyUnit?,
        parseAmount: (String) -> BigDecimal?,
    ): Long? {
        val amount = requiredParsedValue(
            row = row,
            column = column,
            failures = failures,
            invalidReason = DtfInvoiceRowRejectionReason.INVALID_AMOUNT,
            parse = parseAmount,
            invalidMessage = { rawValue -> "${column.label} is not a valid amount: '$rawValue'" },
        )
        if (amount == null || currency == null) return null
        val amountMinor = amount.toMinorUnitsOrNull(currency)
        if (amountMinor == null) {
            failures.add(
                DtfInvoiceRowRejectionReason.INVALID_AMOUNT,
                "${column.label} cannot be stored in ${currency.code} minor units: '${row.cell(column)}'",
            )
        }
        return amountMinor
    }

    private fun <T> requiredParsedValue(
        row: Row,
        column: DtfInvoiceColumn,
        failures: DtfInvoiceRowFailures,
        invalidReason: DtfInvoiceRowRejectionReason,
        parse: (String) -> T?,
        invalidMessage: (String) -> String,
    ): T? {
        val rawValue = row.cell(column).ifEmpty { null }
        if (rawValue == null) {
            failures.add(DtfInvoiceRowRejectionReason.BLANK, "${column.label} is blank")
            return null
        }
        val parsed = parse(rawValue)
        if (parsed == null) {
            failures.add(invalidReason, invalidMessage(rawValue))
        }
        return parsed
    }
}
