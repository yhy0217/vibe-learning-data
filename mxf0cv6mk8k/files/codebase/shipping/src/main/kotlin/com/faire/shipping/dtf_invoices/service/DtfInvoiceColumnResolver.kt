package com.faire.shipping.dtf_invoices.service

import com.faire.csv.rows.Row
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeColumns.Pairs.ColumnPair

internal data class DtfInvoiceColumnMismatch(
    val index: Int,
    val expectedHeaderName: String,
    val actualValue: String?,
)

internal sealed interface DtfInvoiceColumnResolution {
    data class Resolved(
        val headerRowConsumed: Boolean,
        val chargeColumns: DtfInvoiceChargeColumns? = null,
    ) : DtfInvoiceColumnResolution

    data class UnrecognizedLayout(val mismatches: List<DtfInvoiceColumnMismatch>) : DtfInvoiceColumnResolution
}

internal object DtfInvoiceColumnResolver {
    fun resolve(
        columns: List<DtfInvoiceColumn>,
        firstRow: Row,
        chargeColumnLayout: DtfInvoiceChargeColumnLayout? = null,
    ): DtfInvoiceColumnResolution {
        val namedColumns = columns.filter { it.headerName != null }
        check(namedColumns.isEmpty() || namedColumns.size == columns.size) {
            "DtfInvoiceColumn header names must be all-or-nothing per carrier"
        }
        val headerless = namedColumns.isEmpty()
        val layoutFitsColumns = when (chargeColumnLayout) {
            null -> true
            DtfInvoiceChargeColumnLayout.Headerless -> headerless
            is DtfInvoiceChargeColumnLayout.Fixed -> !headerless && chargeColumnLayout.columns.all { it.headerName != null }
            is DtfInvoiceChargeColumnLayout.PairBlock -> !headerless
        }
        check(layoutFitsColumns) {
            "A charge column layout must be headerless exactly when the carrier's columns are, and name its fixed columns"
        }

        val charges = resolveChargeColumns(chargeColumnLayout, firstRow)
        if (headerless) {
            return DtfInvoiceColumnResolution.Resolved(headerRowConsumed = false, chargeColumns = charges.chargeColumns)
        }

        val mismatches = headerMismatches(namedColumns, firstRow) + charges.mismatches
        return if (mismatches.isEmpty()) {
            DtfInvoiceColumnResolution.Resolved(headerRowConsumed = true, chargeColumns = charges.chargeColumns)
        } else {
            DtfInvoiceColumnResolution.UnrecognizedLayout(mismatches)
        }
    }

    private fun resolveChargeColumns(
        layout: DtfInvoiceChargeColumnLayout?,
        firstRow: Row,
    ): DtfInvoiceChargeColumnResolution = when (layout) {
        null -> DtfInvoiceChargeColumnResolution(chargeColumns = null, mismatches = listOf())
        DtfInvoiceChargeColumnLayout.Headerless ->
            DtfInvoiceChargeColumnResolution(chargeColumns = DtfInvoiceChargeColumns.AsDeclared, mismatches = listOf())
        is DtfInvoiceChargeColumnLayout.Fixed -> DtfInvoiceChargeColumnResolution(
            chargeColumns = DtfInvoiceChargeColumns.AsDeclared,
            mismatches = headerMismatches(layout.columns, firstRow),
        )
        is DtfInvoiceChargeColumnLayout.PairBlock -> resolvePairBlock(layout, firstRow)
    }

    private fun resolvePairBlock(
        layout: DtfInvoiceChargeColumnLayout.PairBlock,
        firstRow: Row,
    ): DtfInvoiceChargeColumnResolution {
        val pairs = mutableListOf<ColumnPair>()
        var index = layout.startIndex
        while (true) {
            val suffix = if (pairs.isEmpty()) "" else "_${pairs.size + 1}"
            val first = DtfInvoiceRepeatedColumn(index = index, headerName = layout.firstHeader + suffix)
            val endOfBlock = mismatchOrNull(firstRow, first.index, first.headerName)
            if (endOfBlock != null) {
                val strayPairHeader = firstRow.cells.drop(index).any { cell ->
                    val header = cell.trim()
                    header.startsWith(layout.firstHeader, ignoreCase = true) ||
                        header.startsWith(layout.secondHeader, ignoreCase = true)
                }
                return if (pairs.isEmpty() || strayPairHeader) {
                    DtfInvoiceChargeColumnResolution(chargeColumns = null, mismatches = listOf(endOfBlock))
                } else {
                    DtfInvoiceChargeColumnResolution(chargeColumns = DtfInvoiceChargeColumns.Pairs(pairs), mismatches = listOf())
                }
            }
            val second = DtfInvoiceRepeatedColumn(index = index + 1, headerName = layout.secondHeader + suffix)
            val missingAmount = mismatchOrNull(firstRow, second.index, second.headerName)
            if (missingAmount != null) {
                return DtfInvoiceChargeColumnResolution(chargeColumns = null, mismatches = listOf(missingAmount))
            }
            pairs.add(ColumnPair(first = first, second = second))
            index += 2
        }
    }

    private fun headerMismatches(columns: List<DtfInvoiceColumn>, firstRow: Row): List<DtfInvoiceColumnMismatch> =
        columns.mapNotNull { column -> column.headerName?.let { mismatchOrNull(firstRow, column.index, it) } }

    private fun mismatchOrNull(firstRow: Row, index: Int, expectedHeaderName: String): DtfInvoiceColumnMismatch? {
        val actualValue = firstRow.cells.getOrNull(index)
        if (actualValue?.trim().equals(expectedHeaderName, ignoreCase = true)) {
            return null
        }
        return DtfInvoiceColumnMismatch(index = index, expectedHeaderName = expectedHeaderName, actualValue = actualValue)
    }
}

private data class DtfInvoiceChargeColumnResolution(
    val chargeColumns: DtfInvoiceChargeColumns?,
    val mismatches: List<DtfInvoiceColumnMismatch>,
)
