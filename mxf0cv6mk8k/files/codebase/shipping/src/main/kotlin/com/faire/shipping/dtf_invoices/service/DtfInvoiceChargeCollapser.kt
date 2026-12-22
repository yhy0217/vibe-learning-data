package com.faire.shipping.dtf_invoices.service

import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate

/**
 * One check a charge group failed, carrying the values behind it. [MixedAccountNumber.accountNumbers] are normalized,
 * since that is the form the rows were compared in.
 */
internal sealed interface DtfInvoiceDiscardReason {
    data class RowRejected(val rejectedRowNumbers: List<Int>) : DtfInvoiceDiscardReason

    data class MixedCurrency(val currencies: Set<CurrencyUnit>) : DtfInvoiceDiscardReason

    data class MixedInvoiceDate(val invoiceDates: Set<LocalDate>) : DtfInvoiceDiscardReason

    data class MixedAccountNumber(val accountNumbers: Set<String>) : DtfInvoiceDiscardReason

    data object AmountOverflow : DtfInvoiceDiscardReason
}

internal data class DtfInvoiceDiscardedGroup(
    val chargeKey: DtfInvoiceChargeKey,
    val rowNumbers: List<Int>,
    val discardReasons: List<DtfInvoiceDiscardReason>,
)

internal data class DtfInvoiceCollapseResult(
    val charges: List<DtfCarrierInvoiceCharge>,
    val discardedGroups: List<DtfInvoiceDiscardedGroup>,
)

internal object DtfInvoiceChargeCollapser {
    fun collapse(
        invoiceFeed: DtfInvoiceFeed,
        invoiceRows: List<DtfCarrierInvoiceRow>,
        rejected: List<DtfInvoiceRowIssue.Rejected>,
    ): DtfInvoiceCollapseResult {
        val charges = mutableListOf<DtfCarrierInvoiceCharge>()
        val discardedGroups = mutableListOf<DtfInvoiceDiscardedGroup>()
        val rejectedByKey = rejected.groupBy { it.chargeKey }

        for (groupedRows in invoiceRows.groupBy { row ->
            DtfInvoiceChargeKey(
                carrierInvoiceId = row.carrierInvoiceId,
                trackingCode = row.trackingCode,
            )
        }) {
            val chargeKey = groupedRows.key
            val group = groupedRows.value
            val rejectedRows = rejectedByKey[chargeKey].orEmpty()
            val netChargeAmountMinor = group.map { it.netChargeAmountMinor }.sumExactOrNull()
            val discardReasons = discardReasons(invoiceFeed, group, rejectedRows, netChargeAmountMinor)
            if (netChargeAmountMinor == null || discardReasons.isNotEmpty()) {
                discardedGroups.add(
                    DtfInvoiceDiscardedGroup(
                        chargeKey = chargeKey,
                        rowNumbers = group.map { it.rowNumber } + rejectedRows.map { it.rowNumber },
                        discardReasons = discardReasons,
                    ),
                )
                continue
            }

            val first = group.first()
            charges.add(
                DtfCarrierInvoiceCharge(
                    feed = invoiceFeed,
                    carrierInvoiceId = first.carrierInvoiceId,
                    invoiceDate = first.invoiceDate,
                    trackingCode = first.trackingCode,
                    accountNumber = first.accountNumber,
                    netChargeAmountMinor = netChargeAmountMinor,
                    invoiceCurrency = first.invoiceCurrency,
                    breakdown = breakdownOf(group, netChargeAmountMinor),
                ),
            )
        }

        return DtfInvoiceCollapseResult(
            charges = charges,
            discardedGroups = discardedGroups,
        )
    }

    /**
     * Rows sharing a `(carrierInvoiceId, trackingCode)` key describe one charge, so they must agree on currency,
     * invoice date and account number. A group that disagrees is discarded rather than resolved first-row-wins.
     */
    private fun discardReasons(
        invoiceFeed: DtfInvoiceFeed,
        group: List<DtfCarrierInvoiceRow>,
        rejectedRows: List<DtfInvoiceRowIssue.Rejected>,
        netChargeAmountMinor: Long?,
    ): List<DtfInvoiceDiscardReason> {
        val rowParser = invoiceFeed.invoiceFormat.rowParser
        return listOfNotNull(
            rejectedRows.map { it.rowNumber }.takeIf { it.isNotEmpty() }?.let { DtfInvoiceDiscardReason.RowRejected(it) },
            group.conflicting { it.invoiceCurrency }?.let { DtfInvoiceDiscardReason.MixedCurrency(it) },
            group.conflicting { it.invoiceDate }?.let { DtfInvoiceDiscardReason.MixedInvoiceDate(it) },
            group.conflicting { rowParser.normalizeAccountNumber(it.accountNumber) }
                ?.let { DtfInvoiceDiscardReason.MixedAccountNumber(it) },
            DtfInvoiceDiscardReason.AmountOverflow.takeIf { netChargeAmountMinor == null },
        )
    }

    private fun breakdownOf(group: List<DtfCarrierInvoiceRow>, netChargeAmountMinor: Long): DtfInvoiceChargeBreakdown {
        val rows = group.map { row -> row.chargeComponents ?: return DtfInvoiceChargeBreakdown.NotComputed }
        return DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor, rows)
    }

    private fun <T> List<DtfCarrierInvoiceRow>.conflicting(selector: (DtfCarrierInvoiceRow) -> T): Set<T>? =
        mapTo(mutableSetOf(), selector).takeIf { it.size > 1 }
}
