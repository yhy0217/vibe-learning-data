package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.csv.CsvResult
import com.faire.csv.rows.IParsedRow
import com.faire.csv.rows.RowClassification

internal class ProductRowGroupIterator(
    private val classifiedCsvRows: Iterator<CsvResult.Success<RowClassification<ProductRowParseData>, *>>,
) : Iterator<ProductRowGroup> {
    private var nextClassifiedRow = if (classifiedCsvRows.hasNext()) classifiedCsvRows.next() else null

    override fun hasNext(): Boolean {
        return nextClassifiedRow != null
    }

    override fun next(): ProductRowGroup {
        return scanToNextProductOrEnd()
    }

    private fun scanToNextProductOrEnd(): ProductRowGroup {
        val rows = mutableListOf<IParsedRow<ProductRowParseData>>()
        val productRow = nextClassifiedRow!!
        rows.add(productRow.value.parsedRow)

        nextClassifiedRow = null
        while (classifiedCsvRows.hasNext()) {
            val classifiedRow = classifiedCsvRows.next()
            if (classifiedRow.value is ProductOptionRowClassification) {
                rows.add(classifiedRow.value.parsedRow)
                continue
            }

            if (classifiedRow.value is ProductRowClassification) {
                // It's the next product.
                nextClassifiedRow = classifiedRow
                break
            }
        }

        return ProductRowGroup(rows)
    }
}
