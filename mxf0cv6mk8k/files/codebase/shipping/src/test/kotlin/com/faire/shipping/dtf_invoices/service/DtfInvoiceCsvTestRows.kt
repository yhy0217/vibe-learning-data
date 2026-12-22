package com.faire.shipping.dtf_invoices.service

import com.faire.common.ResourceReader
import com.faire.csv.CsvResult
import com.faire.csv.rows.NonEmptyRowSequence
import com.faire.csv.rows.Row
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeColumns.Pairs.ColumnPair
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Rejected
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Skipped
import com.opencsv.CSVReader
import java.io.StringReader

internal fun sparseRow(number: Int, size: Int, vararg values: Pair<Int, String>): Row {
    val cells = MutableList(size) { "" }
    for ((index, value) in values) {
        cells[index] = value
    }
    return Row(cells, number)
}

internal fun csvRows(csv: String): List<Row> {
    return CSVReader(StringReader(csv)).use { csvReader ->
        NonEmptyRowSequence(csvReader.iterator()).toList()
    }
}

internal fun fixtureRows(resourceName: String): List<Row> = csvRows(ResourceReader.read(resourceName))

internal fun chargePairsOf(header: Row, firstIndices: IntProgression): DtfInvoiceChargeColumns.Pairs {
    return DtfInvoiceChargeColumns.Pairs(
        firstIndices.map { index ->
            ColumnPair(
                first = DtfInvoiceRepeatedColumn(index = index, headerName = header.cells[index]),
                second = DtfInvoiceRepeatedColumn(index = index + 1, headerName = header.cells[index + 1]),
            )
        },
    )
}

internal fun chargeComponent(
    name: String,
    code: String? = null,
    mappingKey: String = code ?: name.uppercase(),
    amountMinor: Long,
    category: DtfInvoiceChargeCategory,
): DtfInvoiceChargeComponent = DtfInvoiceChargeComponent(
    name = name,
    code = code,
    mappingKey = mappingKey,
    amountMinor = amountMinor,
    category = category,
)

internal fun chargeDuty(name: String, code: String? = null, amountMinor: Long): DtfInvoiceChargeDuty =
    DtfInvoiceChargeDuty(code = code, name = name, amountMinor = amountMinor)

internal fun chargeTax(name: String, code: String? = null, amountMinor: Long): DtfInvoiceChargeTax =
    DtfInvoiceChargeTax(code = code, name = name, amountMinor = amountMinor)

internal fun chargeFee(
    name: String,
    code: String? = null,
    amountMinor: Long,
    category: DtfInvoiceChargeCategory.Fee = DtfInvoiceChargeCategory.Fee.Standard,
): DtfInvoiceChargeFee = DtfInvoiceChargeFee(code = code, name = name, amountMinor = amountMinor, category = category)

internal fun CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue>.parsedRow(): DtfCarrierInvoiceRow {
    return (this as CsvResult.Success).value
}

internal fun CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue>.chargeComponents(): List<DtfInvoiceChargeComponent> {
    return rowChargeComponents().components
}

internal fun CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue>.rowChargeComponents(): DtfInvoiceRowChargeComponents {
    return checkNotNull(parsedRow().chargeComponents)
}

internal fun CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue>.skipped(): Skipped {
    return (this as CsvResult.Failure).error as Skipped
}

internal fun CsvResult<DtfCarrierInvoiceRow, DtfInvoiceRowIssue>.rejected(): Rejected {
    return (this as CsvResult.Failure).error as Rejected
}
