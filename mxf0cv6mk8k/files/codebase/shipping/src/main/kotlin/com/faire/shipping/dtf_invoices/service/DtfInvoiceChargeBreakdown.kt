package com.faire.shipping.dtf_invoices.service

internal sealed interface DtfInvoiceChargeBreakdown {
    data object NotComputed : DtfInvoiceChargeBreakdown

    data class Complete(
        val duties: List<DtfInvoiceChargeDuty>,
        val taxes: List<DtfInvoiceChargeTax>,
        val fees: List<DtfInvoiceChargeFee>,
    ) : DtfInvoiceChargeBreakdown {
        val dutiesAmountMinor: Long
            get() = duties.sumOf { it.amountMinor }

        val taxesAmountMinor: Long
            get() = taxes.sumOf { it.amountMinor }

        val feesAmountMinor: Long
            get() = fees.sumOf { it.amountMinor }

        val disbursementFeesAmountMinor: Long
            get() = fees.filter { it.category is DtfInvoiceChargeCategory.Fee.Disbursement }.sumOf { it.amountMinor }
    }

    data class Incomplete(
        val outcome: Outcome,
        val rows: List<DtfInvoiceRowChargeComponents>,
        val gapMinor: Long?,
    ) : DtfInvoiceChargeBreakdown {
        enum class Outcome {
            UNCLASSIFIED,
            LINE_ITEMS_MISMATCH,
            MALFORMED_COMPONENT,
        }
    }
}
