package com.faire.shipping.dtf_invoices.service

import com.faire.csv.CsvResult
import com.faire.csv.rows.Row
import com.faire.shipping.dtf_invoices.service.DtfInvoiceColumnResolution.Resolved
import com.faire.shipping.dtf_invoices.service.DtfInvoiceColumnResolution.UnrecognizedLayout
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Rejected
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Skipped

internal sealed interface DtfInvoiceFileParse {
    data class Parsed(
        val charges: List<DtfCarrierInvoiceCharge>,
        val rowsParsed: Int,
        val skipped: List<Skipped>,
        val rejected: List<Rejected>,
        val discardedGroups: List<DtfInvoiceDiscardedGroup>,
    ) : DtfInvoiceFileParse

    data class UnrecognizedLayout(val mismatches: List<DtfInvoiceColumnMismatch>) : DtfInvoiceFileParse
}

internal object DtfInvoiceCsvFileParser {
    fun parse(
        feed: DtfInvoiceFeed,
        rows: List<Row>,
        billingCurrencyCodesByAccountNumber: Map<String, String>,
        readChargeComponents: Boolean = false,
    ): DtfInvoiceFileParse {
        val format = feed.invoiceFormat
        return parse(
            feed = feed,
            rows = rows,
            configuredAccountNumbers = format.dtfBillingAccountNumbers,
            parser = format.rowParser,
            readChargeComponents = readChargeComponents,
            billingCurrencyCodesByAccountNumber = billingCurrencyCodesByAccountNumber,
        )
    }

    fun parse(
        feed: DtfInvoiceFeed,
        rows: List<Row>,
        configuredAccountNumbers: Set<String>,
        parser: DtfInvoiceRowParser,
        readChargeComponents: Boolean = false,
        billingCurrencyCodesByAccountNumber: Map<String, String> = mapOf(),
    ): DtfInvoiceFileParse {
        val allowedAccountNumbers = configuredAccountNumbers.mapTo(mutableSetOf()) { parser.normalizeAccountNumber(it) }
        val normalizedBillingCurrencyCodesByAccountNumber = billingCurrencyCodesByAccountNumber.mapKeys { (accountNumber, _) ->
            parser.normalizeAccountNumber(accountNumber)
        }
        if (rows.isEmpty()) {
            return DtfInvoiceFileParse.Parsed(
                charges = listOf(),
                rowsParsed = 0,
                skipped = listOf(),
                rejected = listOf(),
                discardedGroups = listOf(),
            )
        }

        val firstRow = rows.first()
        val chargeColumnLayout = parser.chargeColumnLayout.takeIf { readChargeComponents }
        return when (val resolution = DtfInvoiceColumnResolver.resolve(parser.columns, firstRow, chargeColumnLayout)) {
            is UnrecognizedLayout -> DtfInvoiceFileParse.UnrecognizedLayout(resolution.mismatches)
            is Resolved -> {
                val dataRows = if (resolution.headerRowConsumed) {
                    rows.subList(1, rows.size)
                } else {
                    rows
                }
                parseDataRows(
                    feed = feed,
                    parser = parser,
                    dataRows = dataRows,
                    allowedAccountNumbers = allowedAccountNumbers,
                    chargeColumns = resolution.chargeColumns,
                    billingCurrencyCodesByAccountNumber = normalizedBillingCurrencyCodesByAccountNumber,
                )
            }
        }
    }

    private fun parseDataRows(
        feed: DtfInvoiceFeed,
        parser: DtfInvoiceRowParser,
        dataRows: List<Row>,
        allowedAccountNumbers: Set<String>,
        chargeColumns: DtfInvoiceChargeColumns?,
        billingCurrencyCodesByAccountNumber: Map<String, String>,
    ): DtfInvoiceFileParse.Parsed {
        val parsedRows = mutableListOf<DtfCarrierInvoiceRow>()
        val skipped = mutableListOf<Skipped>()
        val rejected = mutableListOf<Rejected>()

        for (row in dataRows) {
            when (val result = parser.parseRow(row, allowedAccountNumbers, chargeColumns, billingCurrencyCodesByAccountNumber)) {
                is CsvResult.Success -> parsedRows.add(result.value)
                is CsvResult.Failure -> when (val issue = result.error) {
                    is Skipped -> skipped.add(issue)
                    is Rejected -> rejected.add(issue)
                }
            }
        }

        val collapsed = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = feed,
            invoiceRows = parsedRows,
            rejected = rejected,
        )
        return DtfInvoiceFileParse.Parsed(
            charges = collapsed.charges,
            rowsParsed = parsedRows.size,
            skipped = skipped,
            rejected = rejected,
            discardedGroups = collapsed.discardedGroups,
        )
    }
}
