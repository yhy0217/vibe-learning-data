package com.faire.shipping.dtf_invoices.service

internal sealed interface DtfInvoiceChargeColumnLayout {
    data object Headerless : DtfInvoiceChargeColumnLayout

    data class Fixed(val columns: List<DtfInvoiceColumn>) : DtfInvoiceChargeColumnLayout

    data class PairBlock(
        val startIndex: Int,
        val firstHeader: String,
        val secondHeader: String,
    ) : DtfInvoiceChargeColumnLayout
}

internal sealed interface DtfInvoiceChargeColumns {
    data object AsDeclared : DtfInvoiceChargeColumns

    data class Pairs(val pairs: List<ColumnPair>) : DtfInvoiceChargeColumns {
        data class ColumnPair(val first: DtfInvoiceColumn, val second: DtfInvoiceColumn)
    }
}
