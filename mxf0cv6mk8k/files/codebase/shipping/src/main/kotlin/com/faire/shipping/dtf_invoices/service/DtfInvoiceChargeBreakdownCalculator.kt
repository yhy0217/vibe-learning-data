package com.faire.shipping.dtf_invoices.service

import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Complete
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Incomplete
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Incomplete.Outcome

internal object DtfInvoiceChargeBreakdownCalculator {
    fun calculate(
        netChargeAmountMinor: Long,
        rows: List<DtfInvoiceRowChargeComponents>,
    ): DtfInvoiceChargeBreakdown {
        if (rows.any { it.malformedComponents.isNotEmpty() }) {
            return Incomplete(outcome = Outcome.MALFORMED_COMPONENT, rows = rows, gapMinor = null)
        }

        val components = rows.flatMap { it.components }
        val componentsAmountMinor = components.map { it.amountMinor }.sumExactOrNull()
        if (componentsAmountMinor != netChargeAmountMinor) {
            return Incomplete(
                outcome = Outcome.LINE_ITEMS_MISMATCH,
                rows = rows,
                gapMinor = componentsAmountMinor?.let { netChargeAmountMinor.minusExactOrNull(it) },
            )
        }

        val duties = components.filter { it.category == DtfInvoiceChargeCategory.Duty }.summedByCodeAndNameOrNull { sameDuty, amountMinor ->
            DtfInvoiceChargeDuty(code = sameDuty.first().code, name = sameDuty.first().name, amountMinor = amountMinor)
        }
        val taxes = components.filter { it.category == DtfInvoiceChargeCategory.Tax }.summedByCodeAndNameOrNull { sameTax, amountMinor ->
            DtfInvoiceChargeTax(code = sameTax.first().code, name = sameTax.first().name, amountMinor = amountMinor)
        }
        val fees = components.feesOrNull()
        if (duties == null || taxes == null || fees == null) {
            return Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = null)
        }

        if (components.any { it.isUnclassified }) {
            return Incomplete(
                outcome = Outcome.UNCLASSIFIED,
                rows = rows,
                gapMinor = components.amountMinorOf(DtfInvoiceChargeCategory.Unknown),
            )
        }

        return Complete(duties = duties, taxes = taxes, fees = fees)
    }

    private fun List<DtfInvoiceChargeComponent>.feesOrNull(): List<DtfInvoiceChargeFee>? {
        val fees = filter { it.category is DtfInvoiceChargeCategory.Fee }.summedByCodeAndNameOrNull { sameFee, amountMinor ->
            DtfInvoiceChargeFee(
                code = sameFee.first().code,
                name = sameFee.first().name,
                amountMinor = amountMinor,
                category = sameFee.firstNotNullOf { it.category as? DtfInvoiceChargeCategory.Fee },
            )
        }
        return fees?.takeIf { entries ->
            entries.filter { it.category is DtfInvoiceChargeCategory.Fee.Disbursement }.map { it.amountMinor }.sumExactOrNull() != null
        }
    }

    private inline fun <T> List<DtfInvoiceChargeComponent>.summedByCodeAndNameOrNull(
        entry: (sameEntry: List<DtfInvoiceChargeComponent>, amountMinor: Long) -> T,
    ): List<T>? {
        val groups = groupBy { it.code to it.name }.values
        val amountsMinor = groups.map { sameEntry -> sameEntry.map { it.amountMinor }.sumExactOrNull() ?: return null }
        if (amountsMinor.sumExactOrNull() == null) {
            return null
        }
        return groups.zip(amountsMinor) { sameEntry, amountMinor -> entry(sameEntry, amountMinor) }
    }

    private fun List<DtfInvoiceChargeComponent>.amountMinorOf(category: DtfInvoiceChargeCategory): Long? =
        filter { it.category == category }.map { it.amountMinor }.sumExactOrNull()

    private fun Long.minusExactOrNull(other: Long): Long? = try {
        Math.subtractExact(this, other)
    } catch (e: ArithmeticException) {
        null
    }
}
