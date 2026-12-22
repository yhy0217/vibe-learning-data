package com.faire.shipping.dtf_invoices.service

import com.faire.csv.rows.Row

internal interface DtfInvoiceColumn {
    val index: Int
    val headerName: String?
}

internal data class DtfInvoiceRepeatedColumn(
    override val index: Int,
    override val headerName: String,
) : DtfInvoiceColumn

internal val DtfInvoiceColumn.label: String
    get() = headerName ?: "column ${index + 1}"

internal fun Row.cell(column: DtfInvoiceColumn): String = cells.getOrNull(column.index).orEmpty()
