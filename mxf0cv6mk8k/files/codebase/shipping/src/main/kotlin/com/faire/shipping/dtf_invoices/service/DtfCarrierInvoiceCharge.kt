package com.faire.shipping.dtf_invoices.service

import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import java.math.BigDecimal
import org.joda.money.Money as JodaMoney

internal data class DtfCarrierInvoiceCharge(
    val feed: DtfInvoiceFeed,
    val carrierInvoiceId: String,
    val invoiceDate: LocalDate,
    val trackingCode: String,
    val accountNumber: String,
    val netChargeAmountMinor: Long,
    val invoiceCurrency: CurrencyUnit,
    val breakdown: DtfInvoiceChargeBreakdown = DtfInvoiceChargeBreakdown.NotComputed,
) {
    val netChargeAmount: BigDecimal
        get() = amountFromMinorUnits(netChargeAmountMinor)

    fun amountFromMinorUnits(amountMinor: Long): BigDecimal = JodaMoney.ofMinor(invoiceCurrency, amountMinor).amount
}

internal fun BigDecimal.toMinorUnitsOrNull(currency: CurrencyUnit): Long? = try {
    JodaMoney.of(currency, stripTrailingZeros()).amountMinorLong
} catch (e: ArithmeticException) {
    null
}

internal fun Iterable<Long>.sumExactOrNull(): Long? = try {
    fold(0L) { total, amountMinor -> Math.addExact(total, amountMinor) }
} catch (e: ArithmeticException) {
    null
}
